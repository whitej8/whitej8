package com.dosed.ui.screens

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dosed.DosedApp
import com.dosed.data.importing.DocumentText
import com.dosed.data.importing.LabelOcr
import com.dosed.domain.ImportPlan
import com.dosed.domain.MedicationListSection
import com.dosed.domain.MedicationForm
import com.dosed.domain.PrescriptionParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalTime

/**
 * The front door: a prescription export, a bottle label, or one typed in.
 *
 * Reading and parsing are elsewhere and are pure; this holds the state the screen draws and the
 * edits made to the rows before they are saved.
 */
class ImportViewModel(private val app: DosedApp) : ViewModel() {

    data class Row(
        val key: Int,
        val name: String,
        val strength: String,
        /**
         * The line it was read from, character for character. The one thing on the screen that
         * cannot be edited, because it is what the row is checked against (SPEC.md section 7).
         */
        val sourceLine: String,
        val note: String?,
        /** The parser marked this one as worth looking at hardest. */
        val lookHarder: Boolean,
        val parsed: PrescriptionParser.ParsedMedicine?,
    )

    sealed interface State {
        /** The picker does not open by itself: landing in a file dialog with no idea why is worse. */
        data object Start : State

        data object Working : State

        /**
         * The document had no medication list in it. Parsing the rest of a clinical export would
         * invent medicines out of allergies and lab panels, so this says so and offers the
         * bottle instead (SPEC.md section 7).
         */
        data object NoMedicationList : State

        data class Problem(val message: String) : State

        data class Review(
            val rows: List<Row>,
            val warnings: List<String>,
            val source: String,
        ) : State

        data object Saved : State
    }

    private val _state = MutableStateFlow<State>(State.Start)
    val state: StateFlow<State> = _state.asStateFlow()

    private var nextKey = 0

    fun readDocument(uri: Uri) {
        _state.value = State.Working
        viewModelScope.launch {
            when (val outcome = DocumentText(app).read(uri)) {
                is DocumentText.Outcome.Text -> locateAndParse(outcome.value)
                DocumentText.Outcome.NoTextLayer -> _state.value = State.Problem(
                    "There is no text in that file to read. If it is a scan or a photograph of " +
                        "a page, photograph a bottle label instead.",
                )
                is DocumentText.Outcome.Unreadable ->
                    _state.value = State.Problem(outcome.reason)
            }
        }
    }

    fun readLabel(image: Uri) {
        _state.value = State.Working
        viewModelScope.launch {
            when (val outcome = LabelOcr(app).read(image)) {
                // A bottle is not a medication list, so there is no section to find on it: what
                // was read goes straight to the parser.
                is LabelOcr.Outcome.Text -> review(
                    PrescriptionParser.parse(outcome.value),
                    source = "Read from the label",
                )
                LabelOcr.Outcome.NothingRead -> _state.value = State.Problem(
                    "No text could be read on that label. Fill the frame with the label and " +
                        "try again.",
                )
                is LabelOcr.Outcome.Unreadable ->
                    _state.value = State.Problem(outcome.reason)
            }
        }
    }

    private fun locateAndParse(document: String) {
        when (val section = MedicationListSection.locate(document)) {
            MedicationListSection.Outcome.NotFound -> _state.value = State.NoMedicationList
            is MedicationListSection.Outcome.Found -> review(
                PrescriptionParser.parse(section.text),
                source = "Read under \"${section.headingLine}\"",
            )
        }
    }

    private fun review(result: PrescriptionParser.Result, source: String) {
        if (result.isEmpty) {
            _state.value = State.Problem(
                result.warnings.firstOrNull()
                    ?: "No medicines could be read from that. Photograph a bottle label instead.",
            )
            return
        }
        _state.value = State.Review(
            rows = result.medicines.map { medicine ->
                Row(
                    key = nextKey++,
                    name = medicine.name,
                    strength = medicine.strength,
                    sourceLine = medicine.sourceLine,
                    note = medicine.notes.firstOrNull(),
                    lookHarder = medicine.confidence == PrescriptionParser.Confidence.LOW,
                    parsed = medicine,
                )
            },
            warnings = result.warnings,
            source = source,
        )
    }

    /** Typing one in: a row with nothing in it, on the screen that already edits rows. */
    fun addByHand() {
        val blank = Row(
            key = nextKey++,
            name = "",
            strength = "",
            sourceLine = "Typed in by hand",
            note = null,
            lookHarder = false,
            parsed = null,
        )
        _state.value = when (val current = _state.value) {
            is State.Review -> current.copy(rows = current.rows + blank)
            else -> State.Review(rows = listOf(blank), warnings = emptyList(), source = "")
        }
    }

    fun setName(key: Int, name: String) = editRow(key) { it.copy(name = name) }

    fun setStrength(key: Int, strength: String) = editRow(key) { it.copy(strength = strength) }

    /**
     * A per-row delete, which says what it does. This is what replaced the checkboxes: a line
     * that is not a medicine at all gets removed, rather than left on the screen unticked.
     */
    fun delete(key: Int) {
        val current = _state.value as? State.Review ?: return
        _state.value = current.copy(rows = current.rows.filterNot { it.key == key })
    }

    private fun editRow(key: Int, change: (Row) -> Row) {
        val current = _state.value as? State.Review ?: return
        _state.value = current.copy(
            rows = current.rows.map { if (it.key == key) change(it) else it },
        )
    }

    fun save() {
        val current = _state.value as? State.Review ?: return
        val medicines = current.rows
            .filter { it.name.isNotBlank() }
            .map { row -> row.parsed?.withEdits(row) ?: typedIn(row) }
        if (medicines.isEmpty()) {
            _state.value = State.Problem("Nothing here has a name yet.")
            return
        }
        viewModelScope.launch {
            app.medicines.saveImported(ImportPlan.from(medicines))
            _state.value = State.Saved
        }
    }

    private fun PrescriptionParser.ParsedMedicine.withEdits(row: Row) =
        copy(name = row.name.trim(), strength = row.strength.trim())

    /**
     * One typed in by hand has no directions to read a schedule from, so it arrives unscheduled
     * and is given its dose times on the schedule screen. Inventing an hour for it is the one
     * thing a schedule must not do.
     */
    private fun typedIn(row: Row) = PrescriptionParser.ParsedMedicine(
        name = row.name.trim(),
        strength = row.strength.trim(),
        form = MedicationForm.UNKNOWN,
        countPerDose = 1,
        timesPerDay = null,
        suggestedTimes = emptyList<LocalTime>(),
        quantity = null,
        asNeeded = true,
        sourceLine = row.sourceLine,
        confidence = PrescriptionParser.Confidence.LOW,
    )
}

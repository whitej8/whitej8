package com.dosed.ui.screens

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dosed.DosedApp
import com.dosed.data.importing.DocumentText
import com.dosed.data.importing.LabelOcr
import com.dosed.domain.ImportPlan
import com.dosed.domain.MedicationListSection
import com.dosed.domain.PrescriptionParser
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.time.LocalDate

/**
 * The front door: a prescription export, or a bottle label.
 *
 * **Nothing is reviewed on the way in.** What was read is saved and the dose times open on it,
 * grouped by time, which is where names, counts, times and what is in each dose are corrected
 * (user, 2026-12-02). A line-by-line check against the source lines came before that screen and
 * is gone: it asked for the same corrections twice, in a place with no times on it.
 *
 * Reading and parsing are elsewhere and are pure. This holds only what the screen draws between
 * picking the file and landing on the dose times.
 */
class ImportViewModel(private val app: DosedApp) : ViewModel() {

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

        /** Written, and the dose times are what opens next. */
        data object Saved : State
    }

    private val _state = MutableStateFlow<State>(State.Start)
    val state: StateFlow<State> = _state.asStateFlow()

    /**
     * The dose times have opened, so this import is over.
     *
     * Without this the screen stays finished: backing out of the dose times lands here, the
     * state still says Saved, and the import hands straight back to the dose times again, which
     * looks like a back button that does nothing.
     */
    fun done() {
        if (_state.value is State.Saved) _state.value = State.Start
    }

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
                is LabelOcr.Outcome.Text -> save(PrescriptionParser.parse(outcome.value))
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
            is MedicationListSection.Outcome.Found ->
                save(PrescriptionParser.parse(section.text))
        }
    }

    private fun save(result: PrescriptionParser.Result) {
        if (result.isEmpty) {
            _state.value = State.Problem(
                result.warnings.firstOrNull()
                    ?: "No medicines could be read from that. Photograph a bottle label instead.",
            )
            return
        }
        // **Expired prescriptions are ignored completely** (user, 2026-12-01). The parser drops
        // them and this drops them again, because this is now the last gate before the database
        // rather than the second of two.
        val today = LocalDate.now()
        val live = result.medicines.filterNot { medicine ->
            medicine.endsOn()?.isBefore(today) == true
        }
        if (live.isEmpty()) {
            _state.value = State.Problem(
                "Every prescription in that file has expired, so there was nothing to import.",
            )
            return
        }
        viewModelScope.launch {
            app.medicines.saveImported(ImportPlan.from(live))
            _state.value = State.Saved
        }
    }
}

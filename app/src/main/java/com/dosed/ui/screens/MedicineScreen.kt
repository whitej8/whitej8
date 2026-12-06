package com.dosed.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.dosed.vision.SizeReference
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dosed.DosedApp
import com.dosed.data.StockKeeper
import com.dosed.data.db.entities.MedicationEntity
import com.dosed.domain.MedicationForm
import com.dosed.ui.common.DosedScreen
import com.dosed.ui.common.HairLine
import com.dosed.ui.common.QuietButton
import com.dosed.ui.common.SectionLabel
import com.dosed.ui.common.SizeReferencePicker
import com.dosed.ui.common.Stepper
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.rememberCoroutineScope
import com.dosed.data.db.entities.MedReferenceEntity
import com.dosed.domain.ReferenceFace
import com.dosed.ui.camera.ReferenceCamera
import com.dosed.ui.common.rememberCameraGrant
import com.dosed.ui.common.appViewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class MedicineViewModel(private val app: DosedApp, private val medicineId: Long) : ViewModel() {

    data class State(
        val medicine: MedicationEntity? = null,
        val doses: List<Pair<String, Int>> = emptyList(),
        val referenceFaces: Int = 0,
        /**
         * How many shapes this medicine has been photographed in.
         *
         * Some supplements come as a mixture in one tub: tablets and softgels, or two sizes of
         * gummy. A pill that fails the check because it is the other shape in the same bottle is
         * a false failure every single day, so a medicine may have as many shapes as it needs
         * (user, 2026-12-04).
         */
        val shapes: Int = 1,
        /** Measured against a card, so the size check has something to check against. */
        val measured: Boolean = false,
        val lookalikeNames: List<String> = emptyList(),
        val gone: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        load()
    }

    private fun load() {
        viewModelScope.launch {
            val medicine = app.database.medicines().byId(medicineId) ?: return@launch
            val references = app.database.medicines().referenceList(medicineId)
            val slots = app.database.schedule().slotList().associateBy { it.id }
            val doses = app.database.schedule().allItemsNow()
                .filter { it.medicationId == medicineId }
                .mapNotNull { item ->
                    slots[item.slotId]?.let {
                        com.dosed.domain.DoseTimeFormat.label(it.minuteOfDay) to item.count
                    }
                }
            val lookalikes = app.database.medicines().lookalikePairsNow()
                .filter { it.medicationIdA == medicineId || it.medicationIdB == medicineId }
                .mapNotNull { pair ->
                    val other = if (pair.medicationIdA == medicineId) {
                        pair.medicationIdB
                    } else {
                        pair.medicationIdA
                    }
                    app.database.medicines().byId(other)?.let { "${it.name} ${it.strength}".trim() }
                }
            _state.value = State(
                medicine = medicine,
                doses = doses,
                referenceFaces = references.count { it.shape == 0 },
                shapes = references.map { it.shape }.distinct().size.coerceAtLeast(1),
                measured = references.any { it.shape == 0 && it.lengthMm != null },
                lookalikeNames = lookalikes,
            )
        }
    }

    /** The next unused shape number, which is where another shape's photographs go. */
    suspend fun nextShape(): Int =
        (app.database.medicines().shapesOf(medicineId).maxOrNull() ?: 0) + 1

    /**
     * Another shape of this medicine, photographed and recorded.
     *
     * The front face only. The back-face question is about whether one side of a pill is enough
     * to recognise it, and it was already answered for this medicine by its first shape.
     */
    fun tookShape(shape: Int, widthMm: Double?, lengthMm: Double?) {
        viewModelScope.launch {
            app.database.medicines().putReference(
                MedReferenceEntity(
                    medicationId = medicineId,
                    face = ReferenceFace.FRONT,
                    shape = shape,
                    path = app.photos.referenceFile(medicineId, ReferenceFace.FRONT, shape)
                        .absolutePath,
                    capturedAtUtcMillis = System.currentTimeMillis(),
                    widthMm = widthMm,
                    lengthMm = lengthMm,
                ),
            )
            load()
        }
    }

    /** Every shape above the first goes, leaving the medicine as it was before any were added. */
    fun forgetExtraShapes() {
        viewModelScope.launch {
            app.database.medicines().shapesOf(medicineId).filter { it > 0 }.forEach {
                app.database.medicines().deleteShape(medicineId, it)
                app.photos.deleteShape(medicineId, it)
            }
            load()
        }
    }

    fun save(name: String, strength: String) {
        val medicine = _state.value.medicine ?: return
        viewModelScope.launch {
            app.database.medicines().update(
                medicine.copy(name = name.trim(), strength = strength.trim()),
            )
            load()
        }
    }

    fun setForm(form: MedicationForm) {
        val medicine = _state.value.medicine ?: return
        viewModelScope.launch {
            app.database.medicines().update(medicine.copy(form = form))
            load()
        }
    }

    /** Back into what the camera looks for, which the walkthrough is the usual way out of. */
    fun setChecked(checked: Boolean) {
        viewModelScope.launch {
            app.database.medicines().setRequiresImage(medicineId, checked)
            load()
        }
    }

    fun setTotal(total: Int?) {
        viewModelScope.launch {
            app.stock.setTotal(medicineId, total)
            load()
        }
    }

    fun setReorderAt(units: Int?) {
        val medicine = _state.value.medicine ?: return
        viewModelScope.launch {
            app.database.medicines().update(medicine.copy(reorderAtOverride = units))
            load()
        }
    }

    fun remove() {
        val medicine = _state.value.medicine ?: return
        viewModelScope.launch {
            app.photos.deleteReferences(medicineId)
            app.database.medicines().delete(medicine)
            _state.value = _state.value.copy(gone = true)
        }
    }
}

/**
 * One medicine, as something to read first: the name, the strength on its own line, which doses
 * it is in, and the prescription it came from (SPEC.md section 7). What can be changed is here
 * too, because this is the only place that knows enough to change it safely.
 */
@Composable
fun MedicineScreen(medicineId: Long, onBack: () -> Unit) {
    val app = LocalContext.current.applicationContext as DosedApp
    val model: MedicineViewModel =
        viewModel(factory = appViewModelFactory(app) { MedicineViewModel(it, medicineId) })
    val state by model.state.collectAsState()
    val medicine = state.medicine
    val scope = rememberCoroutineScope()

    // Another shape of the same medicine, photographed with the app's own camera so it is
    // measured against a card the same way the first one was.
    var capturing by rememberSaveable { mutableStateOf(false) }
    var shape by rememberSaveable { mutableIntStateOf(0) }
    val camera = rememberCameraGrant { capturing = true }

    // Named on the way to the camera rather than kept in Settings (user, 2026-12-04): the
    // retake is the moment the card or the coin is in somebody's hand. Held as the name so it
    // survives the process dying behind the camera, the way `capturing` and `shape` do.
    var referenceName by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by rememberSaveable { mutableStateOf(false) }
    val sizeReference = SizeReference.named(referenceName)

    if (capturing && medicine != null && shape > 0) {
        ReferenceCamera(
            instruction = "${medicine.name} ${medicine.strength}".trim() + ", another shape",
            target = app.photos.referenceFile(medicineId, ReferenceFace.FRONT, shape),
            onTaken = { measured ->
                capturing = false
                model.tookShape(shape, measured.widthMm, measured.lengthMm)
            },
            onCancel = { capturing = false },
            reference = sizeReference,
        )
        return
    }

    if (state.gone) {
        onBack()
        return
    }

    DosedScreen(title = medicine?.name ?: "Medicine", onBack = onBack) {
        if (medicine == null) {
            Text("Not found.", style = MaterialTheme.typography.bodyLarge)
            return@DosedScreen
        }

        var name by rememberSaveable(medicine.id) { mutableStateOf(medicine.name) }
        var strength by rememberSaveable(medicine.id) { mutableStateOf(medicine.strength) }

        // Something to read first: the strength on its own line and where it is taken.
        if (medicine.strength.isNotBlank()) {
            Text(medicine.strength, style = MaterialTheme.typography.headlineSmall)
        }
        Text(
            text = if (state.doses.isEmpty()) {
                "Not in any dose time, so it is never reminded about."
            } else {
                state.doses.joinToString(" and ") { "${it.second} at ${it.first}" }
            },
            style = MaterialTheme.typography.bodyLarge,
        )

        Label("Name and strength")
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.weight(1.4f),
            )
            OutlinedTextField(
                value = strength,
                onValueChange = { strength = it },
                label = { Text("Strength") },
                singleLine = true,
                modifier = Modifier.weight(1f),
            )
        }
        QuietButton(
            label = "Save",
            enabled = name.isNotBlank() &&
                (name != medicine.name || strength != medicine.strength),
        ) { model.save(name, strength) }

        Label("Form")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                MedicationForm.TABLET,
                MedicationForm.HALF_TABLET,
                MedicationForm.CAPSULE,
                MedicationForm.LIQUID,
                MedicationForm.INHALER,
            ).forEach { form ->
                val selected = medicine.form == form
                if (selected) {
                    Button(onClick = {}, contentPadding = PaddingValues(horizontal = 12.dp)) {
                        Text(form.label())
                    }
                } else {
                    OutlinedButton(
                        onClick = { model.setForm(form) },
                        contentPadding = PaddingValues(horizontal = 12.dp),
                    ) { Text(form.label()) }
                }
            }
        }

        Label("The camera")
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Check it in the photo", style = MaterialTheme.typography.bodyLarge)
                Text(
                    text = when {
                        !medicine.requiresImage ->
                            "Listed on the dose screen to read, and not checked"

                        state.referenceFaces >= 2 -> "Both sides photographed"
                        state.referenceFaces == 1 -> "One side photographed"
                        else -> "No photographs yet"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = medicine.requiresImage, onCheckedChange = model::setChecked)
        }

        if (medicine.requiresImage) {
            Text(
                text = if (state.measured) {
                    "Measured against a card or coin, so its size is checked."
                } else {
                    "Photographed with nothing to measure against, so its size is not checked. " +
                        "Retake it with a card or coin beside the pill to have the size " +
                        "checked too."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.shapes > 1) {
                Text(
                    text = "${state.shapes} shapes photographed. Any of them passes the check.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            // Picking the ruler is what starts the camera here: a chip and then a button would
            // be two taps and a button that does nothing until the chip is tapped.
            if (picking) {
                SizeReferencePicker(
                    selected = null,
                    question = "What are you using for size reference?",
                ) { chosen ->
                    referenceName = chosen.name
                    picking = false
                    scope.launch {
                        shape = model.nextShape()
                        if (camera.granted) capturing = true else camera.request()
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                QuietButton("Photograph Another Shape") { picking = true }
                if (state.shapes > 1) {
                    Spacer(Modifier.width(8.dp))
                    QuietButton("Forget Extra Shapes") { model.forgetExtraShapes() }
                }
            }
        }

        if (state.lookalikeNames.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "This and ${state.lookalikeNames.joinToString(", ")} look the same in a " +
                    "photo. At dose time DOSED counts them together, so it will catch one of " +
                    "them missing, but not one taken in place of the other. Check those by eye.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Label("How many are left")
        Counter(
            label = "On hand",
            value = medicine.totalOnHand,
            onChange = model::setTotal,
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("In the box", Modifier.weight(1f))
            Text("${medicine.inOrganizer}", style = MaterialTheme.typography.titleMedium)
        }
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("In the bottle", Modifier.weight(1f))
            Text(
                text = StockKeeper.bottleStock(medicine)?.toString() ?: "Not counted",
                style = MaterialTheme.typography.titleMedium,
            )
        }
        Counter(
            label = "Reorder at",
            value = medicine.reorderAtOverride,
            onChange = model::setReorderAt,
            step = 5,
        )

        medicine.sourceLine?.let { source ->
            Label("The prescription")
            medicine.prescriber?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            medicine.directions?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text(
                text = source,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Spacer(Modifier.height(16.dp))
        TextButton(onClick = model::remove) {
            Text("Remove this medicine", color = MaterialTheme.colorScheme.error)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Label(text: String) {
    SectionLabel(text)
    HairLine()
}

@Composable
private fun Counter(label: String, value: Int?, onChange: (Int?) -> Unit, step: Int = 1) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Stepper(
            // A skipped count is not zero: zero is out of stock, and a skipped count never warns.
            value = value?.toString() ?: "Skipped",
            onDecrease = { onChange(((value ?: 0) - step).coerceAtLeast(0)) },
            onIncrease = { onChange((value ?: 0) + step) },
        )
    }
}

private fun MedicationForm.label(): String = when (this) {
    MedicationForm.TABLET -> "Tablet"
    MedicationForm.HALF_TABLET -> "Half"
    MedicationForm.CAPSULE -> "Capsule"
    MedicationForm.LIQUID -> "Liquid"
    MedicationForm.INHALER -> "Inhaler"
    MedicationForm.INJECTION -> "Injection"
    MedicationForm.PATCH -> "Patch"
    MedicationForm.CREAM -> "Cream"
    MedicationForm.DROPS -> "Drops"
    MedicationForm.UNKNOWN -> "Other"
}

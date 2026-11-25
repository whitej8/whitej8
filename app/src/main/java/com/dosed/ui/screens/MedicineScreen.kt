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
                referenceFaces = app.database.medicines().referenceList(medicineId).size,
                lookalikeNames = lookalikes,
            )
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
        OutlinedButton(
            onClick = { model.save(name, strength) },
            enabled = name.isNotBlank() &&
                (name != medicine.name || strength != medicine.strength),
        ) { Text("Save") }

        Spacer(Modifier.height(8.dp))
        Text(
            text = if (state.doses.isEmpty()) {
                "Not in any dose time, so it is never reminded about."
            } else {
                state.doses.joinToString(" and ") { "${it.second} at ${it.first}" }
            },
            style = MaterialTheme.typography.bodyLarge,
        )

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
                    text = if (medicine.requiresImage) {
                        "${state.referenceFaces} of 2 photographs taken"
                    } else {
                        "Listed on the dose screen to read, and not checked"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Switch(checked = medicine.requiresImage, onCheckedChange = model::setChecked)
        }

        if (state.lookalikeNames.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "This and ${state.lookalikeNames.joinToString(", ")} look the same in a " +
                    "photo. At dose time Dosed counts them together, so it will catch one of " +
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
    Spacer(Modifier.height(14.dp))
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    HorizontalDivider()
}

@Composable
private fun Counter(label: String, value: Int?, onChange: (Int?) -> Unit, step: Int = 1) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        OutlinedButton(
            onClick = { onChange(((value ?: 0) - step).coerceAtLeast(0)) },
            modifier = Modifier.size(44.dp),
            contentPadding = PaddingValues(0.dp),
        ) { Text("−") }
        Text(
            // A skipped count is not zero: zero is out of stock and a skipped count never warns.
            text = value?.toString() ?: "Skipped",
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.width(72.dp).padding(horizontal = 6.dp),
        )
        OutlinedButton(
            onClick = { onChange((value ?: 0) + step) },
            modifier = Modifier.size(44.dp),
            contentPadding = PaddingValues(0.dp),
        ) { Text("+") }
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

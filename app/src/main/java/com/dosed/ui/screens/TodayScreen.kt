package com.dosed.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dosed.DosedApp
import com.dosed.data.ScheduleView
import com.dosed.data.db.entities.MedicationEntity
import com.dosed.domain.DoseTimeFormat
import com.dosed.ui.Destinations
import com.dosed.ui.common.DosedScreen
import com.dosed.ui.common.appViewModelFactory
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.LocalDate

class TodayViewModel(private val app: DosedApp) : ViewModel() {

    data class Live(val eventId: Long, val doseTime: String, val pills: Int, val summary: String)

    val medicines: StateFlow<List<MedicationEntity>> = app.database.medicines().active()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** The day as a ring of dose times, each sized by its neighbours (SPEC.md section 3). */
    val schedule: StateFlow<ScheduleView> = app.schedule.schedule()
        .stateIn(
            viewModelScope,
            SharingStarted.WhileSubscribed(5_000),
            ScheduleView(emptyList(), emptyList()),
        )

    /** A text that could not be sent at all is said out loud: silence is the worst failure. */
    val unsentTexts: StateFlow<Int> = app.caregiver.failedCount()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), 0)

    private val _live = MutableStateFlow<Live?>(null)
    val live: StateFlow<Live?> = _live.asStateFlow()

    private val _lapsed = MutableStateFlow<List<MedicationEntity>>(emptyList())
    val lapsed: StateFlow<List<MedicationEntity>> = _lapsed.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            app.coordinator.tick()
            val open = app.database.doseLog().openList().firstOrNull()
            _live.value = open?.let { event ->
                val slot = app.database.schedule().slot(event.slotId)
                val expectation = app.doses.expectationFor(
                    event.slotId,
                    java.time.Instant.ofEpochMilli(event.scheduledUtcMillis),
                )
                Live(
                    eventId = event.id,
                    doseTime = slot?.let { DoseTimeFormat.label(it.minuteOfDay) } ?: "",
                    pills = expectation.checkedCount,
                    summary = expectation.lines.joinToString(", ") { it.name },
                )
            }

            val today = LocalDate.now()
            _lapsed.value = app.database.medicines().activeList().filter { medicine ->
                medicine.validUntilEpochDay
                    ?.let { LocalDate.ofEpochDay(it).isBefore(today) } ?: false
            }
        }
    }

    /** One tap, and its alarms are armed again immediately. */
    fun renewed(medicine: MedicationEntity) {
        viewModelScope.launch {
            app.database.medicines().update(medicine.copy(validUntilEpochDay = null))
            refresh()
        }
    }
}

/**
 * Today: what is due, what needs attention, and one way in to everything else.
 *
 * The menu is a hamburger at the top left and a screen of its own. Every other thing on here is
 * something that has to be acted on, which is why there is no information on it that is not.
 */
@Composable
fun TodayScreen(onOpen: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as DosedApp
    val model: TodayViewModel = viewModel(factory = appViewModelFactory(app) { TodayViewModel(it) })
    val schedule by model.schedule.collectAsState()
    val live by model.live.collectAsState()
    val lapsed by model.lapsed.collectAsState()
    val unsent by model.unsentTexts.collectAsState()

    DosedScreen(title = "Today", onBack = null, menu = { onOpen(Destinations.MENU) }) {
        live?.let { dose ->
            Surface(
                color = MaterialTheme.colorScheme.primary,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text(
                        text = dose.doseTime,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Text(
                        text = if (dose.pills == 1) "Take 1 pill" else "Take ${dose.pills} pills",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Text(
                        text = dose.summary,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.height(12.dp))
                    Button(
                        onClick = { onOpen(Destinations.dose(dose.eventId)) },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) { Text("Take now") }
                }
            }
        }

        // A permission revoked long after setup is caught here rather than at the dose.
        PermissionBanners(onFix = { })

        if (unsent > 0) {
            Text(
                text = if (unsent == 1) {
                    "A text to your caregiver could not be sent."
                } else {
                    "$unsent texts to your caregiver could not be sent."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
            )
        }

        lapsed.forEach { medicine ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${medicine.name}'s prescription has lapsed.",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = { model.renewed(medicine) }) { Text("Renewed") }
            }
        }

        if (schedule.slots.isEmpty()) {
            Text("No dose times yet.", style = MaterialTheme.typography.bodyLarge)
            MenuRow("Set the dose times") { onOpen(Destinations.DOSE_TIMES) }
        } else {
            Spacer(Modifier.height(8.dp))
            schedule.slots.forEach { slot ->
                HorizontalDivider()
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = slot.label,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = slot.items.sumOf { it.count }.let { count ->
                            if (count == 1) "1 pill" else "$count pills"
                        },
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider()
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
internal fun MenuRow(label: String, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 14.dp),
    ) {
        Text(label, style = MaterialTheme.typography.bodyLarge)
    }
}

/** The menu: destinations, not choices, with the two editing ones first (SPEC.md section 7). */
@Composable
fun MenuScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as DosedApp
    val model: TodayViewModel = viewModel(factory = appViewModelFactory(app) { TodayViewModel(it) })
    val medicines by model.medicines.collectAsState()

    DosedScreen(title = "Menu", onBack = onBack) {
        Label("Edit")
        MenuRow("Doses") { onOpen(Destinations.DOSE_TIMES) }
        HorizontalDivider()
        MenuRow("Medications, ${medicines.size}") { onOpen(Destinations.MEDICATIONS) }

        Label("The rest")
        MenuRow("Reference photos") { onOpen(Destinations.REFERENCE_PHOTOS) }
        HorizontalDivider()
        MenuRow("Import a prescription") { onOpen(Destinations.IMPORT) }
        HorizontalDivider()
        MenuRow("Pill box") { onOpen(Destinations.ORGANIZER) }
        HorizontalDivider()
        MenuRow("History") { onOpen(Destinations.HISTORY) }
        HorizontalDivider()
        MenuRow("Home") { onOpen(Destinations.HOME) }
        HorizontalDivider()
        MenuRow("Settings") { onOpen(Destinations.SETTINGS) }
        HorizontalDivider()
        MenuRow("Set up Dosed") { onOpen(Destinations.SETUP) }
        Spacer(Modifier.height(24.dp))
    }
}

/** Every medicine, each row opening it to be edited. */
@Composable
fun MedicationsScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as DosedApp
    val model: TodayViewModel = viewModel(factory = appViewModelFactory(app) { TodayViewModel(it) })
    val medicines by model.medicines.collectAsState()

    DosedScreen(title = "Medications", onBack = onBack) {
        medicines.forEach { medicine ->
            HorizontalDivider()
            MenuRow("${medicine.name} ${medicine.strength}".trim()) {
                onOpen(Destinations.medicine(medicine.id))
            }
        }
        HorizontalDivider()
        Spacer(Modifier.height(12.dp))
        MenuRow("Import a prescription") { onOpen(Destinations.IMPORT) }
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
}

/** Export, which is also reachable from History where the log itself is. */
@Composable
fun ExportScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    DosedScreen(title = "Export", onBack = onBack) {
        Text(
            text = "The log goes out as a spreadsheet or a black and white PDF, with no images, " +
                "no location and no retake counts in it.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = { onOpen(Destinations.HISTORY) },
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Open History to export") }
    }
}

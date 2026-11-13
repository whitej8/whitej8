package com.pillcheck.ui.patient

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pillcheck.PillCheckApp
import com.pillcheck.domain.DoseItem
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.HouseholdSettings
import com.pillcheck.domain.Medication
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.PrimaryAction
import com.pillcheck.ui.common.SectionCard
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID

private val TIME_LABEL = DateTimeFormatter.ofPattern("h:mm a")

/**
 * As many dose times as she needs, each with the pills that go in it. Every edit is written to
 * the log as a line the watcher phone can read, so a moved dose never reads as a missed one.
 */
@Composable
fun ScheduleScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<DoseSlot?>(null) }

    val slots by produceState(initialValue = emptyList<DoseSlot>()) {
        graph.schedule.observeSlots().collect { value = it }
    }
    val meds by produceState(initialValue = emptyList<Medication>()) {
        graph.medications.observeMedications().collect { value = it }
    }

    editing?.let { slot ->
        SlotEditor(
            slot = slot,
            meds = meds,
            isNew = slots.none { it.id == slot.id },
            onCancel = { editing = null },
            onDelete = {
                scope.launch {
                    graph.schedule.deactivate(slot.id, labelFor(slot))
                    graph.coordinator.rescheduleAll()
                    editing = null
                }
            },
            onSave = { updated ->
                scope.launch {
                    val previous = slots.firstOrNull { it.id == updated.id }
                    val description = when {
                        previous == null ->
                            "${labelFor(updated)} dose added at ${TIME_LABEL.format(updated.timeOfDay)}"
                        previous.timeOfDay != updated.timeOfDay ->
                            "${labelFor(updated)} dose moved to ${TIME_LABEL.format(updated.timeOfDay)}"
                        else -> "${labelFor(updated)} dose changed"
                    }
                    graph.schedule.save(updated, description)
                    graph.coordinator.rescheduleAll()
                    editing = null
                }
            },
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Schedule", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(16.dp))

        if (meds.isEmpty()) {
            SectionCard("Add a med first") {
                Caption("A dose time needs pills to go in it.")
            }
            Spacer(Modifier.height(16.dp))
        }

        LazyColumn(modifier = Modifier.weight(1f)) {
            items(slots, key = { it.id }) { slot ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { editing = slot }
                        .padding(vertical = 14.dp),
                ) {
                    Text(
                        TIME_LABEL.format(slot.timeOfDay),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    Caption(
                        buildString {
                            append("${slot.pillCount} pills")
                            if (slot.label.isNotBlank()) append(" · ${slot.label}")
                            append(" · ${daysLabel(slot.daysOfWeek)}")
                            slot.alertDelayOverrideMinutes?.let {
                                append(" · $it min alert delay")
                            }
                        },
                    )
                }
                HorizontalDivider()
            }
        }

        Spacer(Modifier.height(8.dp))
        PrimaryAction("Add a dose time", enabled = meds.isNotEmpty()) {
            editing = DoseSlot(
                id = UUID.randomUUID().toString(),
                label = "",
                timeOfDay = LocalTime.of(9, 0),
            )
        }
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun SlotEditor(
    slot: DoseSlot,
    meds: List<Medication>,
    isNew: Boolean,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onSave: (DoseSlot) -> Unit,
) {
    var label by remember { mutableStateOf(slot.label) }
    var days by remember { mutableStateOf(slot.daysOfWeek) }
    var items by remember { mutableStateOf(slot.items) }
    var delayOverride by remember {
        mutableStateOf(slot.alertDelayOverrideMinutes?.toString() ?: "")
    }
    val timeState = rememberTimePickerState(
        initialHour = slot.timeOfDay.hour,
        initialMinute = slot.timeOfDay.minute,
        is24Hour = false,
    )

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
    ) {
        Text(
            if (isNew) "New dose time" else "Dose time",
            style = MaterialTheme.typography.headlineMedium,
        )
        Spacer(Modifier.height(16.dp))
        TimePicker(state = timeState)
        Spacer(Modifier.height(16.dp))

        OutlinedTextField(
            value = label,
            onValueChange = { label = it },
            label = { Text("Label (optional)") },
            modifier = Modifier.fillMaxWidth(),
        )

        Spacer(Modifier.height(16.dp))
        Text("Days", style = MaterialTheme.typography.titleLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DayOfWeek.entries.forEach { day ->
                FilterChip(
                    selected = day in days,
                    onClick = {
                        days = if (day in days) days - day else days + day
                    },
                    label = { Text(day.getDisplayName(TextStyle.SHORT, Locale.getDefault())) },
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Text("Pills", style = MaterialTheme.typography.titleLarge)
        meds.forEach { med ->
            val qty = items.firstOrNull { it.medId == med.id }?.qty ?: 0
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(med.display, style = MaterialTheme.typography.bodyLarge)
                    if (med.referenceCount == 0) Caption("not enrolled yet")
                }
                OutlinedButton(onClick = {
                    items = items.filterNot { it.medId == med.id } +
                        if (qty > 0) listOf(DoseItem(med.id, qty - 1)) else emptyList()
                }) { Text("−") }
                Text(
                    "  $qty  ",
                    style = MaterialTheme.typography.titleLarge,
                )
                OutlinedButton(onClick = {
                    items = items.filterNot { it.medId == med.id } + DoseItem(med.id, qty + 1)
                }) { Text("+") }
            }
        }

        Spacer(Modifier.height(16.dp))
        OutlinedTextField(
            value = delayOverride,
            onValueChange = { delayOverride = it.filter(Char::isDigit).take(3) },
            label = { Text("Alert delay for this dose (minutes, optional)") },
            modifier = Modifier.fillMaxWidth(),
        )
        Caption(
            "Leave blank to use the household setting. " +
                "${HouseholdSettings.MIN_ALERT_DELAY_MINUTES} to " +
                "${HouseholdSettings.MAX_ALERT_DELAY_MINUTES} minutes, in 5 minute steps.",
        )

        Spacer(Modifier.height(24.dp))
        PrimaryAction(
            text = "Save",
            enabled = days.isNotEmpty() && items.any { it.qty > 0 },
            onClick = {
                onSave(
                    slot.copy(
                        label = label.trim(),
                        timeOfDay = LocalTime.of(timeState.hour, timeState.minute),
                        daysOfWeek = days,
                        items = items.filter { it.qty > 0 },
                        alertDelayOverrideMinutes = delayOverride.toIntOrNull()
                            ?.let(HouseholdSettings::clampAlertDelay),
                    ),
                )
            },
        )
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onCancel, modifier = Modifier.fillMaxWidth()) { Text("Cancel") }
        if (!isNew) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onDelete, modifier = Modifier.fillMaxWidth()) {
                Text("Remove this dose time")
            }
        }
    }
}

private fun labelFor(slot: DoseSlot): String =
    slot.label.ifBlank { TIME_LABEL.format(slot.timeOfDay) }

private fun daysLabel(days: Set<DayOfWeek>): String = when {
    days.size == 7 -> "every day"
    days.isEmpty() -> "no days"
    else -> days.sortedBy { it.value }
        .joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
}

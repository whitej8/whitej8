package com.pillcheck.ui.screens

import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Offset
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import android.Manifest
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pillcheck.PillCheckApp
import com.pillcheck.domain.DoseItem
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.Medication
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.PrimaryAction
import com.pillcheck.ui.common.SectionCard
import com.pillcheck.ui.common.rememberPermissionAsk
import kotlinx.coroutines.launch
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.format.TextStyle
import java.util.Locale
import java.util.UUID

/**
 * The prescription: as many dose times as they need, each with the medicines and counts.
 * Changes take effect from the next dose time, and any organizer compartment holding a changed
 * dose is marked for re-checking.
 */
@Composable
fun PrescriptionScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()
    var editing by remember { mutableStateOf<DoseSlot?>(null) }

    // A dose time is the moment notifications start to matter: without them the alarm never
    // appears. Asking here is the last point before that is true, and the reason is on screen.
    val notificationAsk = rememberPermissionAsk(Manifest.permission.POST_NOTIFICATIONS)

    val slots by produceState(initialValue = emptyList<DoseSlot>()) {
        graph.prescription.observeSlots().collect { value = it }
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
                    graph.prescription.deactivate(slot.id)
                    graph.signatures.reset(slot.id)
                    graph.coordinator.rescheduleAll()
                    editing = null
                }
            },
            onSave = { updated ->
                notificationAsk.ensure {
                    scope.launch {
                        val previous = slots.firstOrNull { it.id == updated.id }
                        graph.prescription.save(updated)
                        // The learned signature describes the old handful, so a changed dose
                        // starts again rather than comparing against something gone.
                        if (previous != null && previous.items != updated.items) {
                            graph.signatures.reset(updated.id)
                        }
                        graph.coordinator.rescheduleAll()
                        editing = null
                    }
                }
            },
        )
        return
    }

    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        Text("Dose times", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(16.dp))

        if (meds.none { it.enrolled }) {
            SectionCard("Add a medicine and photograph it first") {
                Caption("A dose time needs medicines that the check can recognise.")
            }
            Spacer(Modifier.height(16.dp))
        }

        // Every dose time on one screen, with its medicines under it. Moving one is dragging it
        // onto another time, which is the same thing the day is: this at nine, that at nine in
        // the evening. Reading two screens and editing a list to say that is work nobody should
        // have to do.
        val slotBounds = remember { mutableStateMapOf<String, Rect>() }
        var dragging by remember { mutableStateOf<Pair<String, DoseItem>?>(null) }
        var dragPoint by remember { mutableStateOf(Offset.Zero) }
        val hovered = dragging?.let { (fromId, _) ->
            slotBounds.entries
                .firstOrNull { it.value.contains(dragPoint) && it.key != fromId }
                ?.key
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            slots.forEach { slot ->
                val isTarget = hovered == slot.id
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onGloballyPositioned { slotBounds[slot.id] = it.boundsInRoot() }
                        .padding(vertical = 6.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().clickable { editing = slot },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            DoseSlot.TIME_FORMAT.format(slot.timeOfDay),
                            style = MaterialTheme.typography.headlineSmall,
                        )
                        Spacer(Modifier.width(10.dp))
                        Caption("${slot.pillCount} pills · ${daysLabel(slot.daysOfWeek)}")
                    }

                    slot.items.forEach { item ->
                        val name = meds.firstOrNull { it.id == item.medId }?.display ?: "?"
                        val held = dragging?.second === item
                        var itemAt by remember(slot.id, item) { mutableStateOf(Offset.Zero) }
                        Text(
                            "${item.count} × $name",
                            style = MaterialTheme.typography.bodyLarge,
                            color = if (held) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, top = 8.dp, bottom = 8.dp)
                                .onGloballyPositioned { itemAt = it.boundsInRoot().topLeft }
                                .pointerInput(slot.id, item) {
                                    detectDragGesturesAfterLongPress(
                                        onDragStart = { offset ->
                                            dragging = slot.id to item
                                            dragPoint = itemAt + offset
                                        },
                                        onDrag = { change, amount ->
                                            change.consume()
                                            dragPoint += amount
                                        },
                                        onDragEnd = {
                                            val held2 = dragging
                                            val target = hovered
                                            dragging = null
                                            if (held2 != null && target != null) {
                                                scope.launch {
                                                    move(graph, slots, held2.first, target, held2.second)
                                                }
                                            }
                                        },
                                        onDragCancel = { dragging = null },
                                    )
                                },
                        )
                    }

                    if (isTarget) {
                        Caption("Drop here")
                    }
                }
                HorizontalDivider()
            }
        }

        Spacer(Modifier.height(8.dp))
        PrimaryAction("Add a dose time", enabled = meds.isNotEmpty()) {
            editing = DoseSlot(id = UUID.randomUUID().toString(), timeOfDay = LocalTime.of(9, 0))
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
    var days by remember { mutableStateOf(slot.daysOfWeek) }
    var items by remember { mutableStateOf(slot.items) }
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
        Text("Days", style = MaterialTheme.typography.titleLarge)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DayOfWeek.entries.forEach { day ->
                FilterChip(
                    selected = day in days,
                    onClick = { days = if (day in days) days - day else days + day },
                    label = { Text(day.getDisplayName(TextStyle.SHORT, Locale.getDefault())) },
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        Text("Medicines", style = MaterialTheme.typography.titleLarge)
        meds.forEach { med ->
            val count = items.firstOrNull { it.medId == med.id }?.count ?: 0
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(med.display, style = MaterialTheme.typography.bodyLarge)
                    if (!med.enrolled) Caption("no photos yet")
                }
                OutlinedButton(onClick = {
                    items = items.filterNot { it.medId == med.id } +
                        if (count > 1) listOf(DoseItem(med.id, count - 1)) else emptyList()
                }) { Text("−") }
                Text("  $count  ", style = MaterialTheme.typography.titleLarge)
                OutlinedButton(onClick = {
                    items = items.filterNot { it.medId == med.id } + DoseItem(med.id, count + 1)
                }) { Text("+") }
            }
        }

        Spacer(Modifier.height(24.dp))
        PrimaryAction(
            text = "Save",
            enabled = days.isNotEmpty() && items.any { it.count > 0 },
            onClick = {
                onSave(
                    slot.copy(
                        timeOfDay = LocalTime.of(timeState.hour, timeState.minute),
                        daysOfWeek = days,
                        items = items.filter { it.count > 0 },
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
        Spacer(Modifier.height(24.dp))
    }
}

private fun daysLabel(days: Set<DayOfWeek>): String = when {
    days.size == 7 -> "every day"
    days.isEmpty() -> "no days"
    else -> days.sortedBy { it.value }
        .joinToString(", ") { it.getDisplayName(TextStyle.SHORT, Locale.getDefault()) }
}

/**
 * Move [item] from one dose time to another.
 *
 * Both slots are written, and the signature of each is reset: the learned handful describes
 * what used to be in that dose, and comparing tomorrow's photograph against it after a medicine
 * has moved would be comparing against something that no longer exists.
 */
private suspend fun move(
    graph: com.pillcheck.di.AppGraph,
    slots: List<DoseSlot>,
    fromId: String,
    toId: String,
    item: DoseItem,
) {
    val from = slots.firstOrNull { it.id == fromId } ?: return
    val to = slots.firstOrNull { it.id == toId } ?: return
    val merged = to.items.firstOrNull { it.medId == item.medId }
    val toItems = if (merged == null) {
        to.items + item
    } else {
        to.items.map { if (it.medId == item.medId) it.copy(count = it.count + item.count) else it }
    }
    graph.prescription.save(from.copy(items = from.items.filterNot { it === item }))
    graph.prescription.save(to.copy(items = toItems))
    graph.signatures.reset(from.id)
    graph.signatures.reset(to.id)
    graph.coordinator.rescheduleAll()
}

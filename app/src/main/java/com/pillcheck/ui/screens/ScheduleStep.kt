package com.pillcheck.ui.screens

import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pillcheck.PillCheckApp
import com.pillcheck.domain.AppSettings
import com.pillcheck.domain.DoseItem
import com.pillcheck.domain.DoseSchedule
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.Medication
import com.pillcheck.domain.PrescriptionParser
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.PrimaryAction
import com.pillcheck.ui.common.SectionCard
import kotlinx.coroutines.launch
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** One medicine at one time, in the amount taken then. */
private data class Placement(val line: String, val time: LocalTime, val count: Int)

/** The key the unscheduled pool uses as a drop target. */
private const val UNSCHEDULED = "unscheduled"

private val TIME_SHOWN: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

/**
 * The day laid out as the blocks it actually is, with everything else waiting beside it.
 *
 * No checkboxes. A tick answered a question nobody asked, and it never said whether it meant
 * "I take this" or "remind me about this". A medicine is either in a time block or it is not,
 * and moving it is dragging it. Whatever the prescription did not schedule sits under
 * Unscheduled, visible and left alone, until it is dragged somewhere.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScheduleStep(
    medicines: List<PrescriptionParser.ParsedMedicine>,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()

    val settings by produceState(initialValue = AppSettings()) {
        graph.settings.settings.collect { value = it }
    }
    val firstDose = settings.firstDoseTime
    val ordered = remember(medicines) { DoseSchedule.order(medicines) }

    var placements by remember(medicines, firstDose) {
        mutableStateOf(
            ordered.filter { DoseSchedule.includedByDefault(it) }.flatMap { parsed ->
                val counts = DoseSchedule.countsFor(parsed)
                DoseSchedule.timesFor(counts.size, firstDose).mapIndexed { index, time ->
                    Placement(parsed.sourceLine, time, counts.getOrElse(index) { 1 })
                }
            },
        )
    }
    var extraTimes by remember { mutableStateOf(emptyList<LocalTime>()) }
    var addingTime by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }

    val times = (placements.map { it.time } + extraTimes).distinct().sorted()
    val unscheduled = ordered.filter { parsed -> placements.none { it.line == parsed.sourceLine } }

    val bounds = remember { mutableStateMapOf<String, Rect>() }
    var dragging by remember { mutableStateOf<Placement?>(null) }
    var dragPoint by remember { mutableStateOf(Offset.Zero) }
    val over = bounds.entries
        .firstOrNull { dragging != null && it.value.contains(dragPoint) }
        ?.key

    fun nameOf(line: String): String =
        ordered.firstOrNull { it.sourceLine == line }?.let { parsed ->
            if (parsed.strength.isBlank()) parsed.name else "${parsed.name} ${parsed.strength}"
        } ?: line

    fun drop(held: Placement, target: String?) {
        if (target == null) return
        placements = when (target) {
            UNSCHEDULED -> placements.filterNot { it == held }
            else -> {
                val time = LocalTime.parse(target)
                placements.filterNot { it == held } + held.copy(time = time)
            }
        }
    }

    @Composable
    fun Draggable(held: Placement, label: String) {
        var at by remember(held) { mutableStateOf(Offset.Zero) }
        Text(
            label,
            style = MaterialTheme.typography.bodyLarge,
            color = if (dragging == held) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 10.dp)
                .onGloballyPositioned { at = it.boundsInRoot().topLeft }
                .pointerInput(held) {
                    detectDragGesturesAfterLongPress(
                        onDragStart = { offset ->
                            dragging = held
                            dragPoint = at + offset
                        },
                        onDrag = { change, amount ->
                            change.consume()
                            dragPoint += amount
                        },
                        onDragEnd = {
                            val moving = dragging
                            val target = over
                            dragging = null
                            if (moving != null) drop(moving, target)
                        },
                        onDragCancel = { dragging = null },
                    )
                },
        )
    }

    Text("When to remind you", style = MaterialTheme.typography.headlineLarge)
    Spacer(Modifier.height(6.dp))
    Caption("Hold a medicine and drag it to a time.")
    Spacer(Modifier.height(16.dp))

    times.forEach { time ->
        val key = time.toString()
        val here = placements.filter { it.time == time }
        SectionCard(TIME_SHOWN.format(time)) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .onGloballyPositioned { bounds[key] = it.boundsInRoot() },
            ) {
                if (here.isEmpty()) Caption("Nothing yet")
                here.forEach { placement ->
                    Draggable(placement, "${placement.count} × ${nameOf(placement.line)}")
                }
                if (over == key) Caption("Drop here")
            }
        }
        Spacer(Modifier.height(10.dp))
    }

    SectionCard("Unscheduled") {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .onGloballyPositioned { bounds[UNSCHEDULED] = it.boundsInRoot() },
        ) {
            if (unscheduled.isEmpty()) Caption("Nothing")
            unscheduled.forEach { parsed ->
                Draggable(
                    Placement(parsed.sourceLine, LocalTime.MIDNIGHT, parsed.countPerDose),
                    nameOf(parsed.sourceLine),
                )
            }
            if (over == UNSCHEDULED) Caption("Drop here")
        }
    }

    Spacer(Modifier.height(12.dp))
    OutlinedButton(onClick = { addingTime = true }, modifier = Modifier.fillMaxWidth()) {
        Text("Add a time")
    }

    Spacer(Modifier.height(10.dp))
    PrimaryAction(text = if (saving) "Saving…" else "Next", enabled = !saving) {
        saving = true
        scope.launch {
            // Everything found is saved as a medicine, scheduled or not: an as-needed one is
            // still taken, still counted for refills, and still something to add to a dose by
            // hand later. Only an expired prescription never arrives, and that is decided at
            // parse time rather than here.
            val ids = mutableMapOf<String, String>()
            ordered.forEach { parsed ->
                val medication = Medication(
                    id = UUID.randomUUID().toString(),
                    name = parsed.name,
                    strength = parsed.strength,
                    type = parsed.form,
                    countOnHand = parsed.quantity?.toDouble() ?: 0.0,
                    // Everything the document said, kept rather than summarised away: the
                    // medicine screen reads it back, and a name and a strength alone cannot
                    // be checked against a bottle.
                    prescriber = parsed.prescriber.orEmpty(),
                    instructions = parsed.instructions.orEmpty(),
                    sourceLine = parsed.sourceLine,
                    prescribedOn = parsed.prescribedOn,
                    daySupply = parsed.daySupply,
                    refills = parsed.refills,
                    endsOn = parsed.endsOn(),
                )
                graph.medications.save(medication)
                ids[parsed.sourceLine] = medication.id
            }
            placements.groupBy { it.time }.forEach { (time, held) ->
                graph.prescription.save(
                    DoseSlot(
                        id = UUID.randomUUID().toString(),
                        timeOfDay = time,
                        items = held.mapNotNull { placement ->
                            ids[placement.line]?.let { DoseItem(it, placement.count) }
                        },
                    ),
                )
            }
            graph.coordinator.rescheduleAll()
            onDone()
        }
    }

    if (addingTime) {
        val picker = rememberTimePickerState(initialHour = 9, initialMinute = 0, is24Hour = false)
        AlertDialog(
            onDismissRequest = { addingTime = false },
            title = { Text("Add a time") },
            text = { TimePicker(state = picker) },
            confirmButton = {
                TextButton(
                    onClick = {
                        extraTimes = extraTimes + LocalTime.of(picker.hour, picker.minute)
                        addingTime = false
                    },
                ) { Text("Add") }
            },
            dismissButton = {
                TextButton(onClick = { addingTime = false }) { Text("Cancel") }
            },
        )
    }
}

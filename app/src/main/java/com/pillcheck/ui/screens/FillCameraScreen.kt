package com.pillcheck.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pillcheck.PillCheckApp
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.Organizer
import com.pillcheck.ui.common.AutoCamera
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.rememberAutoCameraState
import com.pillcheck.vision.PillMatcher
import com.pillcheck.vision.VerificationPipeline
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale

/**
 * Fill mode: one photo of the open organizer, checked compartment by compartment before the fill
 * counts. If one photo cannot resolve every compartment -- glare, small compartments -- it falls
 * back to one photo per day.
 *
 * A fill is about the box, not about a dose, so none of this reaches the doctor log. What it does
 * change is the pill count, because that is the moment pills leave the bottle.
 */
@Composable
fun FillCameraScreen(onFinished: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }
    val cameraState = rememberAutoCameraState()

    var organizer by remember { mutableStateOf<Organizer?>(null) }
    var slots by remember { mutableStateOf<List<DoseSlot>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var perDayMode by remember { mutableStateOf(false) }
    var dayIndex by remember { mutableIntStateOf(0) }
    var result by remember { mutableStateOf<VerificationPipeline.FillResult?>(null) }
    var done by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(Unit) {
        organizer = graph.organizer.current()
        slots = graph.prescription.slots()
        loading = false
    }

    val layout = organizer
    if (loading) {
        Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
            Text("Opening the camera…", style = MaterialTheme.typography.titleLarge)
        }
        return
    }
    if (layout == null || !layout.enabled || layout.compartments.isEmpty()) {
        Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
            Text("No organizer set up", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Caption("Set the number of days and which dose each compartment holds first.")
            Spacer(Modifier.height(24.dp))
            Button(onClick = onFinished, modifier = Modifier.fillMaxWidth()) { Text("Back") }
        }
        return
    }

    done?.let { message ->
        Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
            Text(message, style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(24.dp))
            Button(onClick = onFinished, modifier = Modifier.fillMaxWidth()) { Text("Done") }
        }
        return
    }

    val startDate = layout.refillDate ?: LocalDate.now(zone)
    val slotsPerDay = layout.slotsPerDay.coerceAtLeast(1)
    val days = if (perDayMode) 1 else layout.days

    fun labelFor(day: Int, slotIndex: Int): String {
        val absoluteDay = if (perDayMode) dayIndex else day
        val date = startDate.plusDays(absoluteDay.toLong())
        val dayName = date.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
        val slotId = layout.compartmentsFor(absoluteDay).getOrNull(slotIndex)?.slotId
        val slot = slots.firstOrNull { it.id == slotId }
        val period = when {
            slot == null -> "#${slotIndex + 1}"
            slotsPerDay <= 2 -> if (slot.timeOfDay.hour < 12) "AM" else "PM"
            else -> DoseSlot.TIME_FORMAT.format(slot.timeOfDay)
        }
        return "$dayName $period"
    }

    AutoCamera(
        state = cameraState,
        guide = if (perDayMode) {
            "Day ${dayIndex + 1} of ${layout.days}: ${labelFor(0, 0)}"
        } else {
            "Open organizer, all ${layout.days} days in view"
        },
        expected = "Lie it flat and keep the light off the plastic",
        busy = busy,
        onCaptured = { bitmap ->
            busy = true
            scope.launch {
                // Read once, outside the lambda: expectationFor is not a suspend function.
                val names = graph.medications.namesById()
                val outcome = graph.vision.verifyFill(
                    source = bitmap,
                    days = days,
                    slotsPerDay = slotsPerDay,
                    labelFor = ::labelFor,
                    expectationFor = { day, slotIndex ->
                        val absoluteDay = if (perDayMode) dayIndex else day
                        val slotId = layout.compartmentsFor(absoluteDay)
                            .getOrNull(slotIndex)?.slotId
                        val slot = slots.firstOrNull { it.id == slotId }
                        if (slot == null) {
                            null
                        } else {
                            slotId!! to slot.items.map { item ->
                                PillMatcher.Expectation(
                                    medId = item.medId,
                                    count = item.count,
                                    name = names[item.medId] ?: "medicine",
                                )
                            }
                        }
                    },
                )
                result = outcome
                busy = false

                if (outcome is VerificationPipeline.FillResult.NeedsPerDay && !perDayMode) {
                    perDayMode = true
                }
                if (outcome is VerificationPipeline.FillResult.Checked && outcome.allOk) {
                    val lastDay = if (perDayMode) dayIndex else layout.days - 1
                    // Pills leave the bottle at a verified fill, so the counts drop here.
                    val filledDays = if (perDayMode) 1 else layout.days
                    slots.forEach { slot ->
                        val compartments = layout.compartments.count { it.slotId == slot.id }
                        if (compartments == 0) return@forEach
                        val perDay = compartments / layout.days.coerceAtLeast(1)
                        slot.items.forEach { item ->
                            graph.medications.decrementCount(
                                item.medId,
                                item.count * perDay.coerceAtLeast(1) * filledDays,
                            )
                        }
                    }
                    graph.organizer.recordVerifiedFill(startDate.plusDays(lastDay.toLong()))
                    if (perDayMode && dayIndex < layout.days - 1) {
                        dayIndex += 1
                        result = null
                        cameraState.arm()
                    } else {
                        graph.notifications.cancel(com.pillcheck.notify.Notifications.FILL_KEY)
                        done = "Fill checked and logged"
                    }
                    return@launch
                }
                cameraState.armOnChange()
            }
        },
        onError = { cameraState.arm() },
    ) {
        val outcome = result
        if (outcome != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(16.dp)
                    .background(Color.Black.copy(alpha = 0.8f))
                    .padding(16.dp),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 280.dp)
                        .verticalScroll(rememberScrollState()),
                ) {
                    when (outcome) {
                        is VerificationPipeline.FillResult.Quality -> Text(
                            outcome.message,
                            color = Color.White,
                            style = MaterialTheme.typography.titleLarge,
                        )

                        is VerificationPipeline.FillResult.NeedsPerDay -> Text(
                            outcome.message,
                            color = Color.White,
                            style = MaterialTheme.typography.titleLarge,
                        )

                        is VerificationPipeline.FillResult.Checked -> {
                            val problems = outcome.problems.filter { it.message != null }
                            if (problems.isEmpty()) {
                                Text(
                                    "All compartments match.",
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleLarge,
                                )
                            } else {
                                Text(
                                    "Fix these, and it rechecks by itself:",
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleLarge,
                                )
                                Spacer(Modifier.height(8.dp))
                                problems.forEach { problem ->
                                    Text(
                                        problem.message.orEmpty(),
                                        color = Color.White,
                                        style = MaterialTheme.typography.bodyLarge,
                                        modifier = Modifier.padding(vertical = 3.dp),
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    if (!perDayMode) {
                        OutlinedButton(
                            onClick = {
                                perDayMode = true
                                result = null
                                cameraState.arm()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("One photo per day instead") }
                    }
                    TextButton(onClick = onFinished, modifier = Modifier.fillMaxWidth()) {
                        Text("Finish later", color = Color.White)
                    }
                }
            }
        }
    }
}

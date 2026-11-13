package com.pillcheck.ui.patient

import android.graphics.Bitmap
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pillcheck.PillCheckApp
import com.pillcheck.data.repo.summarizeMismatch
import com.pillcheck.domain.DoseEvent
import com.pillcheck.domain.DoseItem
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.DoseStatus
import com.pillcheck.domain.DoseTimeline
import com.pillcheck.domain.HeldDosePolicy
import com.pillcheck.domain.OverrideReason
import com.pillcheck.domain.PillMatchDetail
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.PalmCamera
import com.pillcheck.ui.common.PrimaryAction
import com.pillcheck.ui.common.SectionCard
import com.pillcheck.vision.PillMatcher
import com.pillcheck.vision.VerificationPipeline
import com.pillcheck.work.SyncWorker
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId

private sealed interface CaptureState {
    data object Camera : CaptureState
    data object Checking : CaptureState
    data class Done(
        val result: VerificationPipeline.Result,
        val slot: DoseSlot?,
        val eventId: String?,
        val photoUri: String?,
        val logged: DoseStatus?,
    ) : CaptureState

    data class Problem(val message: String) : CaptureState
}

/**
 * Capture and result, in one screen because they are one moment for her: palm up, shutter,
 * answer. Three outcomes, exactly as specced -- Verified, Mismatch, Can't tell.
 *
 * Verified logs itself: there is nothing to decide, so making her tap again would be friction
 * for its own sake. Mismatch and Can't tell always wait for her.
 */
@Composable
fun CaptureScreen(
    eventId: String?,
    onFinished: () -> Unit,
) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }
    var state by remember { mutableStateOf<CaptureState>(CaptureState.Camera) }
    var retakes by remember { mutableIntStateOf(0) }

    when (val current = state) {
        CaptureState.Camera -> PalmCamera(
            guide = "Pills in your palm, inside the outline",
            shutterLabel = "Check pills",
            busy = false,
            onCaptured = { bitmap ->
                state = CaptureState.Checking
                scope.launch {
                    state = runCheck(graph, bitmap, eventId, zone)
                }
            },
            onError = { state = CaptureState.Problem(it) },
        )

        CaptureState.Checking -> Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
        ) {
            Spacer(Modifier.height(64.dp))
            CircularProgressIndicator()
            Spacer(Modifier.height(16.dp))
            Text("Checking…", style = MaterialTheme.typography.titleLarge)
        }

        is CaptureState.Problem -> Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
            Text("Couldn't check that", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(12.dp))
            Caption(current.message)
            Spacer(Modifier.height(24.dp))
            PrimaryAction("Retake") { state = CaptureState.Camera }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onFinished, modifier = Modifier.fillMaxWidth()) {
                Text("Back")
            }
        }

        is CaptureState.Done -> ResultView(
            state = current,
            retakes = retakes,
            onRetake = {
                retakes += 1
                scope.launch { current.eventId?.let { graph.doseLog.bumpRetake(it) } }
                state = CaptureState.Camera
            },
            onLog = { status, reason ->
                scope.launch {
                    val id = current.eventId
                    if (id == null) {
                        graph.doseLog.logAsNeeded(
                            medIds = emptyList(),
                            photoUri = current.photoUri,
                        )
                    } else {
                        graph.coordinator.clearWithPhoto(
                            eventId = id,
                            status = status,
                            photoUri = current.photoUri,
                            matchDetail = current.result.details,
                            reason = reason,
                        )
                    }
                    SyncWorker.syncNow(context)
                    onFinished()
                }
            },
            onDone = onFinished,
        )
    }
}

/**
 * Resolve which dose this photo belongs to, run the pipeline, and log it straight away if it
 * came back Verified.
 */
private suspend fun runCheck(
    graph: com.pillcheck.di.AppGraph,
    bitmap: Bitmap,
    requestedEventId: String?,
    zone: ZoneId,
): CaptureState {
    val now = Instant.now()
    val settings = graph.settings.currentSettings()

    // A photo can satisfy exactly one slot. Either the notification named it, or we pick the
    // nearest open slot whose early window is open.
    val resolved: Pair<DoseSlot, Instant>? = when {
        requestedEventId != null -> {
            val event = graph.doseLog.event(requestedEventId)
            val slotId = event?.slotId ?: requestedEventId.substringBefore('@')
            val slot = graph.schedule.slot(slotId)
            val scheduledAt = event?.scheduledAt
                ?: requestedEventId.substringAfter('@', "").toLongOrNull()
                    ?.let(Instant::ofEpochMilli)
            if (slot != null && scheduledAt != null) slot to scheduledAt else null
        }

        else -> DoseTimeline.slotForPhoto(
            slots = graph.schedule.slots(),
            now = now,
            zone = zone,
            settings = settings,
            clearedIds = graph.doseLog.clearedIds(),
        )
    }

    val expected: List<DoseItem> = resolved?.first?.items ?: emptyList()
    val result = graph.vision.verify(bitmap, expected)
    val photoUri = graph.photos.saveDosePhoto(
        bitmap,
        resolved?.let { DoseEvent.idFor(it.first.id, it.second) } ?: "asneeded",
    )

    val eventId = resolved?.let { (slot, scheduledAt) ->
        graph.doseLog.ensurePending(
            slot = slot,
            scheduledAt = scheduledAt,
            alertDelay = DoseTimeline.alertDelay(slot, settings),
            now = now,
        ).id
    }

    // Verified is the only outcome that logs itself.
    var logged: DoseStatus? = null
    if (result.verdict == PillMatcher.Verdict.VERIFIED && eventId != null) {
        graph.coordinator.clearWithPhoto(
            eventId = eventId,
            status = DoseStatus.VERIFIED,
            photoUri = photoUri,
            matchDetail = result.details,
            now = now,
        )
        logged = DoseStatus.VERIFIED
    }

    return CaptureState.Done(
        result = result,
        slot = resolved?.first,
        eventId = eventId,
        photoUri = photoUri,
        logged = logged,
    )
}

@Composable
private fun ResultView(
    state: CaptureState.Done,
    retakes: Int,
    onRetake: () -> Unit,
    onLog: (DoseStatus, OverrideReason?) -> Unit,
    onDone: () -> Unit,
) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    var reason by remember { mutableStateOf<OverrideReason?>(null) }
    val heldPolicy by produceState(initialValue = HeldDosePolicy.EMPTY_PALM_PHOTO) {
        value = graph.settings.currentSettings().heldDosePolicy
    }
    val alertDelayMinutes by produceState(initialValue = 30) {
        value = graph.settings.currentSettings().alertDelayMinutes
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
    ) {
        when (state.result.verdict) {
            PillMatcher.Verdict.VERIFIED -> {
                Text("Verified", style = MaterialTheme.typography.headlineLarge)
                Spacer(Modifier.height(8.dp))
                Caption("${state.result.detectedCount} pills, all matching this dose. Logged.")
            }

            PillMatcher.Verdict.MISMATCH -> {
                Text("Doesn't match", style = MaterialTheme.typography.headlineLarge)
                Spacer(Modifier.height(8.dp))
                Caption(summarizeMismatch(state.result.details) ?: "The pills don't match the dose.")
            }

            PillMatcher.Verdict.CANT_TELL -> {
                Text("Can't tell", style = MaterialTheme.typography.headlineLarge)
                Spacer(Modifier.height(8.dp))
                Caption(state.result.retakeMessage ?: "Try that photo again.")
            }
        }

        Spacer(Modifier.height(20.dp))

        if (state.result.details.isNotEmpty()) {
            SectionCard("Per pill") {
                state.result.details.forEach { detail ->
                    Spacer(Modifier.height(4.dp))
                    Text(detailLine(detail), style = MaterialTheme.typography.bodyLarge)
                    HorizontalDivider()
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        state.result.secondOpinion?.let { review ->
            SectionCard("Second opinion") { Caption(review.comment) }
            Spacer(Modifier.height(12.dp))
        }

        Caption(
            "Checked in ${state.result.elapsedMillis} ms · " +
                "${if (state.result.usedDetector) "detector" else "segmentation"} · " +
                state.result.embedderName,
        )
        Spacer(Modifier.height(8.dp))
        Caption(context.getString(com.pillcheck.R.string.label_authority))
        Spacer(Modifier.height(24.dp))

        when (state.result.verdict) {
            PillMatcher.Verdict.VERIFIED -> PrimaryAction("Done", onDone)

            PillMatcher.Verdict.MISMATCH -> {
                PrimaryAction("Retake", onRetake)
                Spacer(Modifier.height(16.dp))
                Text("Or log it anyway", style = MaterialTheme.typography.titleLarge)
                Caption("The watcher phone is told, with the reason you pick.")
                Spacer(Modifier.height(8.dp))
                OverrideReason.entries.forEach { option ->
                    OutlinedButton(
                        onClick = { reason = option },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    ) {
                        Text(
                            if (reason == option) "✓ ${option.label}" else option.label,
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                PrimaryAction(
                    text = "Log as override",
                    enabled = reason != null && state.eventId != null,
                    onClick = { onLog(DoseStatus.OVERRIDE, reason) },
                )
            }

            PillMatcher.Verdict.CANT_TELL -> {
                PrimaryAction("Retake", onRetake)
                Spacer(Modifier.height(16.dp))
                if (retakes >= 2 && state.eventId != null) {
                    Caption(
                        "Two retakes didn't help. Logging it as unverified also alerts the " +
                            "watcher phone.",
                    )
                    Spacer(Modifier.height(8.dp))
                    OutlinedButton(
                        onClick = { onLog(DoseStatus.UNVERIFIED, null) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Log as unverified") }
                } else {
                    Caption("Retake up to twice; after that you can log it as unverified.")
                }

                // Held dose: an empty palm photographed deliberately, when the doctor said skip.
                if (heldPolicy == HeldDosePolicy.EMPTY_PALM_PHOTO &&
                    state.result.detectedCount == 0 &&
                    state.eventId != null
                ) {
                    Spacer(Modifier.height(16.dp))
                    OutlinedButton(
                        onClick = { onLog(DoseStatus.HELD, null) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Doctor said skip — log as held") }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        OutlinedButton(onClick = onDone, modifier = Modifier.fillMaxWidth()) {
            Text("Leave it open")
        }
        Spacer(Modifier.height(8.dp))
        Caption(
            "Leaving it open keeps the reminder sounding every $alertDelayMinutes minutes " +
                "until a photo clears it.",
        )
    }
}

private fun detailLine(detail: PillMatchDetail): String {
    val name = detail.medName ?: "Unknown pill"
    return when (detail.verdict) {
        PillMatchDetail.Verdict.MATCH -> "$name · ${detail.detected} of ${detail.expected} ✓"
        PillMatchDetail.Verdict.COUNT_ONLY ->
            "$name · ${detail.detected} of ${detail.expected} (count only — lookalikes)"
        PillMatchDetail.Verdict.MISSING -> "$name · ${-detail.delta} missing"
        PillMatchDetail.Verdict.EXTRA -> "$name · ${detail.delta} extra"
        PillMatchDetail.Verdict.UNKNOWN -> "${detail.detected} pill(s) not recognised"
    }
}

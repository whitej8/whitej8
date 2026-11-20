package com.pillcheck.ui.screens

import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.Lifecycle
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.runtime.DisposableEffect
import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.pillcheck.domain.DoseEvent
import com.pillcheck.domain.ExpectedDose
import com.pillcheck.ui.common.AutoCamera
import com.pillcheck.ui.common.rememberAutoCameraState
import com.pillcheck.vision.PillMatcher
import com.pillcheck.vision.VerificationPipeline
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val TIME = DateTimeFormatter.ofPattern("h:mm a")

/**
 * The hot path: the alarm opens straight onto this, the camera takes the photo by itself, and a
 * match closes the dose. One tap, under 15 seconds.
 *
 * Results are drawn over the live preview and a fix retakes automatically, so a bad first photo
 * costs them no taps either.
 */
@Composable
fun DoseCameraScreen(
    eventId: String?,
    onFinished: () -> Unit,
    onReEnroll: (String) -> Unit,
) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()
    val zone = remember { ZoneId.systemDefault() }
    val cameraState = rememberAutoCameraState()

    var expectation by remember { mutableStateOf<ExpectedDose.Expectation?>(null) }
    var resolving by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<VerificationPipeline.Result?>(null) }
    var logged by remember { mutableStateOf<String?>(null) }
    var cameraError by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(eventId) {
        val resolved = if (eventId != null) {
            val slotId = eventId.substringBefore('@')
            val scheduledAt = eventId.substringAfter('@', "").toLongOrNull()
                ?.let(Instant::ofEpochMilli)
            val slot = graph.prescription.slot(slotId)
            if (slot != null && scheduledAt != null) slot to scheduledAt else null
        } else {
            graph.coordinator.openDose()
        }
        expectation = resolved?.let { (slot, at) -> graph.coordinator.expectationFor(slot, at) }
        resolving = false
    }

    // Looking at the camera is answering the alarm, so it stops making a noise. Leaving
    // without clearing the dose starts it again: a dose that is still open has to keep asking,
    // and putting the phone down mid-photograph is exactly how one gets forgotten.
    val lifecycleOwner = LocalLifecycleOwner.current
    val pending = expectation
    DisposableEffect(lifecycleOwner, pending, logged) {
        val observer = LifecycleEventObserver { _, event ->
            if (pending == null || logged != null) return@LifecycleEventObserver
            val id = DoseEvent.idFor(pending.slot.id, pending.scheduledAt)
            when (event) {
                Lifecycle.Event.ON_RESUME -> graph.notifications.cancelDoseAlarm(id)
                Lifecycle.Event.ON_PAUSE -> scope.launch {
                    graph.notifications.showDoseAlarm(
                        eventId = id,
                        doseName = pending.slot.name,
                        pillCount = pending.totalCount,
                        scheduledAt = pending.scheduledAt,
                        awayFromHome = false,
                        fullScreen = graph.settings.current().fullScreenAlarm,
                    )
                }

                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (resolving) {
        Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
            Text("Opening the camera…", style = MaterialTheme.typography.titleLarge)
        }
        return
    }

    val current = expectation
    if (current == null) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("No dose is open", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                "A dose can be photographed from its early window until its missed cutoff.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onFinished, modifier = Modifier.fillMaxWidth()) { Text("Back") }
        }
        return
    }

    logged?.let { message ->
        // The dose is done, so the app is done. Leaving it on a screen the phone owner then has
        // to dismiss is one more thing between them and getting on with the morning.
        val activity = remember(context) { context.findActivity() }
        LaunchedEffect(message) {
            kotlinx.coroutines.delay(1_200)
            if (activity != null) activity.finishAndRemoveTask() else onFinished()
        }
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text(message, style = MaterialTheme.typography.headlineMedium)
        }
        return
    }

    AutoCamera(
        state = cameraState,
        guide = "${TIME.format(current.scheduledAt.atZone(zone))} dose",
        expected = current.summary,
        busy = busy,
        onCaptured = { bitmap: Bitmap ->
            busy = true
            cameraError = null
            scope.launch {
                val signature = graph.signatures.forSlot(current.slot.id)
                val outcome = graph.vision.verifyDose(bitmap, current, signature)
                result = outcome
                busy = false

                if (outcome is VerificationPipeline.Result.Checked && outcome.matched) {
                    graph.coordinator.onPhotoMatched(current, outcome.descriptor)
                    logged = "Dosed"
                    return@launch
                }
                if (outcome is VerificationPipeline.Result.Checked &&
                    outcome.comparison.kind.isWrongMedicine
                ) {
                    graph.coordinator.onWrongMedicinePhoto(current, outcome.comparison)
                }
                // Fixing the problem retakes by itself: the gate waits for the picture to change.
                cameraState.armOnChange()
            }
        },
        onError = { message ->
            result = null
            busy = false
            // Camera errors are rare and transient, so they reuse the result overlay.
            cameraError = message
            cameraState.arm()
        },
    ) {
        val outcome = result
        val overrideMessage = cameraError
        if (outcome != null || overrideMessage != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .fillMaxWidth()
                    .padding(20.dp)
                    .background(Color.Black.copy(alpha = 0.78f))
                    .padding(20.dp),
            ) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        overrideMessage ?: outcome?.message.orEmpty(),
                        color = Color.White,
                        style = MaterialTheme.typography.titleLarge,
                    )
                    val checked = outcome as? VerificationPipeline.Result.Checked
                    if (checked?.comparison?.canLogPartial == true) {
                        Spacer(Modifier.height(16.dp))
                        Button(
                            onClick = {
                                scope.launch {
                                    graph.coordinator.onLogPartial(current, checked.comparison)
                                    logged = "Partial dose logged"
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Log partial dose") }
                    }

                    // The medicine the check could not account for: the one a refill would
                    // have changed, and the one "Medication changed" re-photographs.
                    val suspect = checked?.let { result ->
                        current.asDoseItems().firstOrNull { item ->
                            (result.comparison.takenCounts[item.medId] ?: 0) < item.count
                        }?.medId
                    }

                    if (checked != null) {
                        Spacer(Modifier.height(20.dp))
                        TextButton(
                            onClick = {
                                scope.launch {
                                    graph.coordinator.onSelfCleared(current)
                                    logged = "Dosed"
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Ignore", color = Color.White) }

                        Button(
                            onClick = {
                                result = null
                                cameraState.arm()
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Retake image") }

                        if (suspect != null) {
                            Spacer(Modifier.height(8.dp))
                            // Taken, and then straight to a new photo of the one that changed,
                            // so tomorrow's dose does not fail the same way.
                            TextButton(
                                onClick = {
                                    scope.launch {
                                        graph.coordinator.onSelfCleared(current)
                                        onReEnroll(suspect)
                                    }
                                },
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Medication changed", color = Color.White) }
                        }
                    }
                }
            }
        }
    }
}

/** The Activity behind a Compose [android.content.Context], for closing the app on a match. */
private fun android.content.Context.findActivity(): android.app.Activity? {
    var current = this
    while (current is android.content.ContextWrapper) {
        if (current is android.app.Activity) return current
        current = current.baseContext
    }
    return null
}

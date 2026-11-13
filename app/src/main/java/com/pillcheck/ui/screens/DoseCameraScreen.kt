package com.pillcheck.ui.screens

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
 * costs her no taps either.
 */
@Composable
fun DoseCameraScreen(eventId: String?, onFinished: () -> Unit) {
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
        LaunchedEffect(message) {
            kotlinx.coroutines.delay(1_200)
            onFinished()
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
                    logged = "${TIME.format(current.scheduledAt.atZone(zone))} dose logged"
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
                    Spacer(Modifier.height(8.dp))
                    TextButton(onClick = onFinished, modifier = Modifier.fillMaxWidth()) {
                        Text("Leave it open", color = Color.White)
                    }
                }
            }
        }
    }
}

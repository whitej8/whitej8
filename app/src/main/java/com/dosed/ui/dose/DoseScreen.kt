package com.dosed.ui.dose

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dosed.DosedApp
import com.dosed.domain.DoseStatus
import com.dosed.ui.common.DosedScreen
import com.dosed.ui.common.appViewModelFactory
import com.dosed.vision.AutoCapture
import java.util.concurrent.Executors

/**
 * The dose: the camera, the check over the live preview, and the way out.
 *
 * The camera runs first for any dose that has something to photograph. There is no button that
 * clears such a dose without a capture having been taken, and the two exceptions are both here:
 * a dose whose contents cannot be photographed at all, and a camera that cannot start (SPEC.md
 * sections 3 and 4).
 */
@Composable
fun DoseScreen(eventId: Long, onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as DosedApp
    val model: DoseViewModel =
        viewModel(factory = appViewModelFactory(app) { DoseViewModel(it, eventId) })
    val state by model.state.collectAsState()

    var hasCamera = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
        PackageManager.PERMISSION_GRANTED
    val askCamera = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCamera = granted
        if (!granted) {
            model.cameraFailed("Dosed does not have permission to use the camera.")
        }
    }

    LaunchedEffect(state.nothingToPhotograph, hasCamera) {
        if (!state.nothingToPhotograph && !hasCamera) askCamera.launch(Manifest.permission.CAMERA)
    }

    LaunchedEffect(state.closed) {
        if (state.closed != null) onBack()
    }

    when {
        state.closed == DoseStatus.TAKEN -> YouDosed()
        state.nothingToPhotograph -> NothingToPhotograph(state, model::takePlain, onBack)
        state.cameraUnavailable != null || !hasCamera -> NoCamera(state, model::clearByHand, onBack)
        else -> Camera(eventId, model, state, onBack)
    }
}

/** The pass. It says so and gets out of the way. */
@Composable
private fun YouDosed() {
    Surface(color = Color(0xFF101218), modifier = Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                text = "You Dosed",
                style = MaterialTheme.typography.displaySmall,
                color = Color(0xFFFDFBF4),
            )
        }
    }
}

@Composable
private fun Camera(
    eventId: Long,
    model: DoseViewModel,
    state: DoseViewModel.State,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { Executors.newSingleThreadExecutor() }
    val autoCapture = remember { AutoCapture() }

    DisposableEffect(Unit) {
        onDispose {
            // The preview is released when the screen goes: a camera left bound is a battery
            // bill that only shows up on a device.
            runCatching { ProcessCameraProvider.getInstance(context).get().unbindAll() }
            executor.shutdown()
        }
    }

    Box(Modifier.fillMaxSize().background(Color(0xFF101218))) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                val previewView = PreviewView(viewContext)
                // The screen stays on while the camera is open: someone holding pills is not
                // touching the phone, and the display timing out mid-capture was found by use.
                previewView.keepScreenOn = true

                val future = ProcessCameraProvider.getInstance(viewContext)
                future.addListener({
                    val provider = runCatching { future.get() }.getOrNull()
                    if (provider == null) {
                        model.cameraFailed("The camera could not start.")
                        return@addListener
                    }

                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val capture = ImageCapture.Builder()
                        .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                        .build()
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()

                    var captureBound = true
                    provider.unbindAll()
                    val bound = runCatching {
                        provider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            capture,
                            analysis,
                        )
                    }
                    if (bound.isFailure) {
                        // Budget hardware refuses preview, still capture and analysis together.
                        // Analysis then does the capturing, and the screen says so rather than
                        // falling back silently (SPEC.md section 5).
                        captureBound = false
                        model.analysingPreviewDirectly()
                        runCatching {
                            provider.bindToLifecycle(
                                lifecycleOwner,
                                CameraSelector.DEFAULT_BACK_CAMERA,
                                preview,
                                analysis,
                            )
                        }.onFailure {
                            model.cameraFailed("The camera could not start.")
                            return@addListener
                        }
                    }

                    analysis.setAnalyzer(executor) { frame ->
                        onFrame(frame, autoCapture, captureBound, capture, model, executor)
                    }
                }, ContextCompat.getMainExecutor(viewContext))

                previewView
            },
        )

        Column(
            modifier = Modifier.fillMaxSize().safeDrawingPadding(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = onBack) { Text("Close", color = Color(0xFFFDFBF4)) }
                Text(
                    text = state.doseName,
                    style = MaterialTheme.typography.titleMedium,
                    color = Color(0xFFFDFBF4),
                )
            }

            Column(
                modifier = Modifier.fillMaxWidth().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (state.problem == null) {
                    state.expectation?.let { expectation ->
                        Text(
                            text = expectation.checked.joinToString("   ") {
                                "${it.name} ${it.count}"
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFC6C8D2),
                        )
                        if (expectation.listed.isNotEmpty()) {
                            Text(
                                text = "Also take: " + expectation.listed.joinToString(", ") {
                                    "${it.name} ${it.strength}".trim()
                                },
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFFC6C8D2),
                            )
                        }
                    }
                    if (state.checking) {
                        CircularProgressIndicator(color = Color(0xFFFDFBF4))
                    } else {
                        Text(
                            text = "Hold still",
                            style = MaterialTheme.typography.titleMedium,
                            color = Color(0xFFFDFBF4),
                        )
                    }
                } else {
                    Text(
                        text = "SOMETHING'S NOT RIGHT",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFFFF9B9B),
                    )
                    Text(
                        text = state.problem,
                        style = MaterialTheme.typography.headlineSmall,
                        color = Color(0xFFFDFBF4),
                    )
                    // After the same failure three times running the coaching stops: repeating
                    // advice that has not worked is how someone gives up on the app.
                    if (!state.escalated) {
                        state.fix?.let {
                            Text(
                                text = "$it The photo retakes itself when the pills change.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = Color(0xFFC6C8D2),
                            )
                        }
                    } else {
                        Text(
                            text = "You can clear this dose by hand.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color(0xFFC6C8D2),
                        )
                    }

                    if (state.usingFallbackMatcher) {
                        Text(
                            text = "Matching without the pill model, so it cannot tell two " +
                                "similar tablets apart.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF9FA1AC),
                        )
                    }
                    if (state.analysisOnly) {
                        Text(
                            text = "This camera cannot preview and photograph at once, so the " +
                                "picture comes from the preview.",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFF9FA1AC),
                        )
                    }

                    // On screen from the first failure, never behind a retake quota.
                    Override(promoted = state.escalated, onClick = model::clearByHand)
                    if (state.escalated && state.caregiverNumber != null) {
                        CallCaregiver(state.caregiverName, state.caregiverNumber)
                    }
                }
                Spacer(Modifier.height(4.dp))
            }
        }
    }
}

@Composable
private fun Override(promoted: Boolean, onClick: () -> Unit) {
    if (promoted) {
        Button(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().height(54.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = Color(0xFFFDFBF4),
                contentColor = Color(0xFF262B74),
            ),
        ) { Text("I checked, these are right") }
    } else {
        OutlinedButton(
            onClick = onClick,
            modifier = Modifier.fillMaxWidth().height(54.dp),
        ) { Text("I checked, these are right", color = Color(0xFFFDFBF4)) }
    }
}

/**
 * The button says Call and then the caregiver's name, never the word "caregiver": someone who
 * has failed three photos in a row does not need a role title. ACTION_DIAL needs no permission.
 */
@Composable
private fun CallCaregiver(name: String?, number: String) {
    val context = LocalContext.current
    OutlinedButton(
        onClick = {
            runCatching {
                context.startActivity(
                    android.content.Intent(
                        android.content.Intent.ACTION_DIAL,
                        android.net.Uri.parse("tel:$number"),
                    ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        },
        modifier = Modifier.fillMaxWidth().height(54.dp),
    ) { Text("Call ${name ?: number}", color = Color(0xFFFDFBF4)) }
}

@Composable
private fun NothingToPhotograph(
    state: DoseViewModel.State,
    onTaken: () -> Unit,
    onBack: () -> Unit,
) {
    DosedScreen(title = state.doseName, onBack = onBack) {
        // Nothing to capture, so there is no camera and nothing is sent. The friction is gone,
        // which is the consequence of a choice made per medicine (SPEC.md section 4).
        state.expectation?.listed?.forEach { line ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = line.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Text(text = line.strength, style = MaterialTheme.typography.bodyLarge)
            }
        }
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onTaken,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Taken") }
    }
}

/**
 * The one escape hatch. If the camera cannot start at all the dose still closes, and the text to
 * the caregiver says so. Principle 2 outranks principle 3.
 */
@Composable
private fun NoCamera(
    state: DoseViewModel.State,
    onClear: () -> Unit,
    onBack: () -> Unit,
) {
    DosedScreen(title = state.doseName, onBack = onBack) {
        Surface(
            color = MaterialTheme.colorScheme.errorContainer,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp)) {
                Text(
                    text = "The camera cannot start.",
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
                Text(
                    text = state.cameraUnavailable
                        ?: "Dosed does not have permission to use it.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        }
        state.expectation?.checked?.forEach { line ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "${line.name} ${line.strength}".trim(),
                    modifier = Modifier.weight(1f),
                )
                Text(text = "${line.count}")
            }
        }
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onClear,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("I checked, these are right") }
    }
}

/** One analysis frame: steadiness, and the capture when it is time. */
private fun onFrame(
    frame: ImageProxy,
    autoCapture: AutoCapture,
    captureBound: Boolean,
    capture: ImageCapture,
    model: DoseViewModel,
    executor: java.util.concurrent.Executor,
) {
    try {
        val bitmap = runCatching { frame.toBitmap() }.getOrNull() ?: return
        val small = bitmap.scaledToCheckSize(160)
        val signature = AutoCapture.signatureOf(small.toPixels())
        if (autoCapture.offer(signature, System.currentTimeMillis()) != AutoCapture.Decision.CAPTURE) {
            return
        }
        autoCapture.captured(signature)

        if (!captureBound) {
            // Analysis is the capture: lower resolution, and said so on screen.
            model.captured(bitmap.scaledToCheckSize(960))
            return
        }

        capture.takePicture(
            executor,
            object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    val full = runCatching { image.toBitmap() }.getOrNull()
                    image.close()
                    full?.let { model.captured(it.scaledToCheckSize(960)) }
                }

                override fun onError(exception: ImageCaptureException) {
                    model.cameraFailed("The camera could not take the photo.")
                }
            },
        )
    } finally {
        frame.close()
    }
}

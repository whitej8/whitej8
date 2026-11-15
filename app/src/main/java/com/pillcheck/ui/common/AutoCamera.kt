package com.pillcheck.ui.common

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import com.pillcheck.vision.AutoCaptureAnalyzer
import com.pillcheck.vision.AutoCaptureGate

/**
 * Lets the screen re-arm auto-capture after a failed check without needing a tap: the gate waits
 * until the picture actually changes, which is what "fixing the pills retakes automatically"
 * means in practice.
 */
class AutoCameraState {
    internal var analyzer: AutoCaptureAnalyzer? = null
    internal var lastFrame: FloatArray? = null

    /** Ready to fire again straight away. */
    fun arm() {
        analyzer?.gate?.arm()
    }

    fun hold() {
        analyzer?.gate?.disarm()
    }

    /** After a failed check: fire again only once the frame is meaningfully different. */
    fun armOnChange() {
        val reference = lastFrame
        val gate = analyzer?.gate ?: return
        if (reference == null) gate.arm() else gate.requireChangeFrom(reference)
    }
}

@Composable
fun rememberAutoCameraState(): AutoCameraState = remember { AutoCameraState() }

/**
 * Live CameraX preview that takes the photo by itself once the medicines are in frame, in focus
 * and steady for about a second. The shutter is a manual fallback, and there is no confirm step:
 * the image goes straight to the check.
 *
 * In-app capture only. There is no gallery import and no share-in, because the proof is a live
 * photo and a file picker would quietly turn it into something else.
 */
@Composable
fun AutoCamera(
    state: AutoCameraState,
    guide: String,
    expected: String?,
    busy: Boolean,
    onCaptured: (Bitmap) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
    overlay: @Composable BoxScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { ContextCompat.getMainExecutor(context) }
    val reportError = onError

    // Setup offers the camera permission but does not force it, and nothing used to re-ask
    // here, so arriving without it produced a black preview and no explanation. Ask at the
    // moment the camera is actually needed, which is also when the reason is obvious.
    var cameraGranted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var cameraRefused by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        cameraGranted = granted
        cameraRefused = !granted
    }
    LaunchedEffect(Unit) {
        if (!cameraGranted) permissionLauncher.launch(Manifest.permission.CAMERA)
    }

    if (!cameraGranted) {
        Column(
            modifier = modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center,
        ) {
            Text("The camera is needed here", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(8.dp))
            Text(
                if (cameraRefused) {
                    "Pill Check can't check a dose without it. If the prompt stopped appearing, " +
                        "turn the camera on for Pill Check in Android's app settings."
                } else {
                    "The photo is the proof, and it is never stored."
                },
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(Modifier.height(24.dp))
            PrimaryAction("Allow the camera") {
                permissionLauncher.launch(Manifest.permission.CAMERA)
            }
            if (cameraRefused) {
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                    Uri.fromParts("package", context.packageName, null),
                                ),
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Open app settings") }
            }
        }
        return
    }

    val controller = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE or CameraController.IMAGE_ANALYSIS)
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
        }
    }

    var autoCaptureAvailable by remember { mutableStateOf(true) }

    val capture: () -> Unit = remember {
        {
            controller.takePicture(
                executor,
                object : ImageCapture.OnImageCapturedCallback() {
                    override fun onCaptureSuccess(image: ImageProxy) {
                        val bitmap = runCatching { image.toUprightBitmap() }.getOrNull()
                        image.close()
                        if (bitmap == null) reportError("Couldn't read that photo.") else onCaptured(bitmap)
                    }

                    override fun onError(exception: ImageCaptureException) {
                        reportError(exception.message ?: "Camera error")
                    }
                },
            )
        }
    }

    // Auto-capture waits for her to hold still, so she is handling pills rather than touching
    // the screen -- and the display timeout runs out from under her, locking the phone
    // mid-dose. Hold the screen awake for as long as the camera is open.
    val view = LocalView.current
    DisposableEffect(view) {
        view.keepScreenOn = true
        onDispose { view.keepScreenOn = false }
    }

    DisposableEffect(lifecycleOwner) {
        val analyzer = AutoCaptureAnalyzer(AutoCaptureGate()) { frame ->
            state.lastFrame = frame
            capture()
        }
        state.analyzer = analyzer
        controller.setImageAnalysisAnalyzer(executor, analyzer)

        // Preview, still capture and frame analysis at once is not guaranteed on every camera,
        // and a failed bind is silent: the preview simply stays black. Drop frame analysis if
        // the three of them will not bind, which costs auto-capture but leaves a working
        // camera and a shutter rather than a dead screen.
        val bound = runCatching { controller.bindToLifecycle(lifecycleOwner) }.isSuccess
        if (!bound) {
            controller.clearImageAnalysisAnalyzer()
            state.analyzer = null
            controller.setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            runCatching { controller.bindToLifecycle(lifecycleOwner) }
                .onFailure { reportError("This phone's camera could not be opened.") }
                .onSuccess { autoCaptureAvailable = false }
        }

        onDispose {
            controller.clearImageAnalysisAnalyzer()
            controller.unbind()
            state.analyzer = null
        }
    }

    Box(modifier = modifier.fillMaxSize()) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PreviewView(ctx).apply {
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                    this.controller = controller
                }
            },
        )

        // Framing guide: all medicines in view, not touching.
        Canvas(modifier = Modifier.fillMaxSize()) {
            val inset = size.minDimension * 0.10f
            val boxSize = Size(size.width - inset * 2, (size.width - inset * 2) * 0.75f)
            drawRoundRect(
                color = Color.White.copy(alpha = 0.8f),
                topLeft = Offset(inset, (size.height - boxSize.height) / 2f),
                size = boxSize,
                cornerRadius = CornerRadius(24f, 24f),
                style = Stroke(width = 5f),
            )
        }

        Column(
            modifier = Modifier.fillMaxSize().padding(20.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(guide, color = Color.White, style = MaterialTheme.typography.titleLarge)
                if (!expected.isNullOrBlank()) {
                    Text(
                        expected,
                        color = Color.White,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            if (busy) {
                CircularProgressIndicator(color = Color.White)
            } else {
                OutlinedButton(onClick = capture, modifier = Modifier.fillMaxWidth()) {
                    Text(if (autoCaptureAvailable) "Take it now" else "Tap to take the photo")
                }
            }
        }

        overlay()
    }
}

/** CameraX hands back a rotated buffer; the pipeline wants it the way she held the phone. */
internal fun ImageProxy.toUprightBitmap(): Bitmap {
    val bitmap = toBitmap()
    val rotation = imageInfo.rotationDegrees
    if (rotation == 0) return bitmap
    val matrix = Matrix().apply { postRotate(rotation.toFloat()) }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}

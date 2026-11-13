package com.pillcheck.ui.common

import android.graphics.Bitmap
import android.graphics.Matrix
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.view.CameraController
import androidx.camera.view.LifecycleCameraController
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.Canvas
import androidx.core.content.ContextCompat

/**
 * Live CameraX preview with a palm outline guide. No gallery import: the proof is a live photo,
 * and allowing a file picker would quietly turn it into something else.
 */
@Composable
fun PalmCamera(
    guide: String,
    shutterLabel: String,
    busy: Boolean,
    onCaptured: (Bitmap) -> Unit,
    onError: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val executor = remember { ContextCompat.getMainExecutor(context) }
    // Named apart from the capture callback's own onError, which takes an exception.
    val reportError = onError

    val controller = remember {
        LifecycleCameraController(context).apply {
            setEnabledUseCases(CameraController.IMAGE_CAPTURE)
            cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
            imageCaptureMode = ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY
        }
    }

    DisposableEffect(lifecycleOwner) {
        controller.bindToLifecycle(lifecycleOwner)
        onDispose { controller.unbind() }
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

        // The guide is why the check works: a palm filling a known outline makes palm width a
        // usable yardstick for pill size.
        Canvas(modifier = Modifier.fillMaxSize()) {
            val inset = size.minDimension * 0.12f
            val boxSize = Size(size.width - inset * 2, size.width - inset * 2)
            drawRoundRect(
                color = Color.White.copy(alpha = 0.85f),
                topLeft = Offset(inset, (size.height - boxSize.height) / 2f),
                size = boxSize,
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(boxSize.width / 2.2f),
                style = Stroke(width = 6f),
            )
        }

        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                guide,
                color = Color.White,
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.fillMaxWidth(),
            )
            if (busy) {
                CircularProgressIndicator(color = Color.White)
            } else {
                PrimaryAction(
                    text = shutterLabel,
                    onClick = {
                        controller.takePicture(
                            executor,
                            object : ImageCapture.OnImageCapturedCallback() {
                                override fun onCaptureSuccess(image: ImageProxy) {
                                    val bitmap = runCatching { image.toUprightBitmap() }.getOrNull()
                                    image.close()
                                    if (bitmap == null) reportError("Couldn't read that photo")
                                    else onCaptured(bitmap)
                                }

                                override fun onError(exception: ImageCaptureException) {
                                    reportError(exception.message ?: "Camera error")
                                }
                            },
                        )
                    },
                )
            }
        }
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

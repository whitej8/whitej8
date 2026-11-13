package com.pillcheck.vision

import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy

/**
 * Feeds CameraX preview frames to [AutoCaptureGate].
 *
 * Only the luma plane is read, downsampled by nearest-neighbour into a fixed 160x120 buffer, so
 * this costs almost nothing per frame and never allocates a bitmap.
 */
class AutoCaptureAnalyzer(
    val gate: AutoCaptureGate = AutoCaptureGate(),
    private val onCapture: (lastFrame: FloatArray) -> Unit,
) : ImageAnalysis.Analyzer {

    private val buffer = FloatArray(AutoCaptureGate.ANALYSIS_WIDTH * AutoCaptureGate.ANALYSIS_HEIGHT)

    override fun analyze(imageProxy: ImageProxy) {
        try {
            if (!readLuma(imageProxy)) return
            val decision = gate.offer(
                luma = buffer,
                width = AutoCaptureGate.ANALYSIS_WIDTH,
                height = AutoCaptureGate.ANALYSIS_HEIGHT,
                nowMillis = System.currentTimeMillis(),
            )
            if (decision == AutoCaptureGate.Decision.CAPTURE) onCapture(buffer.copyOf())
        } finally {
            imageProxy.close()
        }
    }

    private fun readLuma(imageProxy: ImageProxy): Boolean {
        val plane = imageProxy.planes.firstOrNull() ?: return false
        val source = plane.buffer
        val rowStride = plane.rowStride
        val pixelStride = plane.pixelStride
        val sourceWidth = imageProxy.width
        val sourceHeight = imageProxy.height
        if (sourceWidth <= 0 || sourceHeight <= 0) return false

        var index = 0
        for (y in 0 until AutoCaptureGate.ANALYSIS_HEIGHT) {
            val sy = y * sourceHeight / AutoCaptureGate.ANALYSIS_HEIGHT
            val rowStart = sy * rowStride
            for (x in 0 until AutoCaptureGate.ANALYSIS_WIDTH) {
                val sx = x * sourceWidth / AutoCaptureGate.ANALYSIS_WIDTH
                val offset = rowStart + sx * pixelStride
                buffer[index++] = if (offset < source.limit()) {
                    (source.get(offset).toInt() and 0xFF).toFloat()
                } else {
                    0f
                }
            }
        }
        return true
    }
}

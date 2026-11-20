package com.pillcheck.vision

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.objectdetector.ObjectDetector
import java.io.Closeable

/**
 * Phase 3: a MediaPipe object detector fine-tuned with Model Maker on about 150 of their own
 * logged photos, boxes labelled by hand. Dropped in as an asset; when it is absent the
 * pipeline uses [PillSegmenter] instead and nothing else changes.
 *
 * The detector only says "pill here"; identity still comes from the embedding match against them
 * own references, so a new med never needs a new detector.
 */
class PillDetector private constructor(
    private val detector: ObjectDetector,
) : Closeable {

    fun detect(bitmap: Bitmap): List<ImageOps.Box> {
        val image = BitmapImageBuilder(bitmap).build()
        return runCatching {
            detector.detect(image).detections().mapNotNull { detection ->
                val box = detection.boundingBox()
                val left = box.left.toInt().coerceIn(0, bitmap.width - 1)
                val top = box.top.toInt().coerceIn(0, bitmap.height - 1)
                val right = box.right.toInt().coerceIn(left, bitmap.width - 1)
                val bottom = box.bottom.toInt().coerceIn(top, bitmap.height - 1)
                if (right <= left || bottom <= top) null
                else ImageOps.Box(left, top, right, bottom)
            }
        }.onFailure { Log.w(TAG, "detection failed", it) }.getOrDefault(emptyList())
    }

    override fun close() = detector.close()

    companion object {
        private const val TAG = "PillDetector"
        const val MODEL_ASSET = "pill_detector.tflite"

        fun createOrNull(context: Context): PillDetector? {
            if (!context.hasAsset(MODEL_ASSET)) return null
            return runCatching {
                val options = ObjectDetector.ObjectDetectorOptions.builder()
                    .setBaseOptions(
                        BaseOptions.builder().setModelAssetPath(MODEL_ASSET).build(),
                    )
                    .setRunningMode(RunningMode.IMAGE)
                    .setScoreThreshold(0.4f)
                    .setMaxResults(24)
                    .build()
                PillDetector(ObjectDetector.createFromOptions(context, options))
            }.onFailure { Log.w(TAG, "detector unavailable, using segmentation", it) }.getOrNull()
        }
    }
}

package com.pillcheck.vision

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.imageembedder.ImageEmbedder
import java.io.Closeable
import kotlin.math.sqrt

/** Turns a cropped pill into a vector that can be compared to their enrolled references. */
interface PillEmbedder : Closeable {
    val name: String
    fun embed(crop: Bitmap): FloatArray
    override fun close() = Unit
}

/**
 * MediaPipe Image Embedder over a bundled TFLite model.
 *
 * The model is an app asset rather than a download, because this APK is sideloaded and may well
 * run on a phone that never sees the Play Store. If the asset is missing the factory falls back,
 * so a debug build without the model still works end to end.
 */
class MediaPipeEmbedder private constructor(
    private val embedder: ImageEmbedder,
) : PillEmbedder {

    override val name = "mediapipe"

    override fun embed(crop: Bitmap): FloatArray {
        val image = BitmapImageBuilder(crop).build()
        val result = embedder.embed(image)
        val vector = result.embeddingResult().embeddings().firstOrNull()?.floatEmbedding()
            ?: return FloatArray(0)
        return vector
    }

    override fun close() = embedder.close()

    companion object {
        private const val TAG = "MediaPipeEmbedder"
        const val MODEL_ASSET = "pill_embedder.tflite"

        fun createOrNull(context: Context): MediaPipeEmbedder? {
            if (!context.hasAsset(MODEL_ASSET)) return null
            return runCatching {
                val options = ImageEmbedder.ImageEmbedderOptions.builder()
                    .setBaseOptions(
                        BaseOptions.builder().setModelAssetPath(MODEL_ASSET).build(),
                    )
                    .setRunningMode(RunningMode.IMAGE)
                    .setQuantize(false)
                    .setL2Normalize(true)
                    .build()
                MediaPipeEmbedder(ImageEmbedder.createFromOptions(context, options))
            }.onFailure { Log.w(TAG, "embedder unavailable, using fallback", it) }.getOrNull()
        }
    }
}

/**
 * Fallback descriptor when no embedder model is bundled: a coarse Lab histogram of the crop plus
 * a small edge-orientation signature. Weaker than a learned embedding -- it will struggle to
 * separate two white round tablets -- but it keeps the whole pipeline honest and runnable, and
 * the matcher's distance threshold means a weak descriptor produces "Can't tell" rather than a
 * confident wrong answer.
 */
class HistogramEmbedder : PillEmbedder {

    override val name = "histogram"

    override fun embed(crop: Bitmap): FloatArray {
        val width = crop.width
        val height = crop.height
        if (width == 0 || height == 0) return FloatArray(0)
        val pixels = IntArray(width * height)
        crop.getPixels(pixels, 0, width, 0, 0, width, height)
        val all = IntArray(pixels.size) { it }
        val colour = ImageOps.labHistogram(pixels, all)
        val gray = ImageOps.toGray(pixels)
        val edges = orientationHistogram(gray, width, height)
        val combined = FloatArray(colour.size + edges.size)
        colour.copyInto(combined, 0)
        edges.copyInto(combined, colour.size)
        return l2Normalize(combined)
    }

    private fun orientationHistogram(gray: FloatArray, width: Int, height: Int): FloatArray {
        val bins = FloatArray(ORIENTATION_BINS)
        if (width < 3 || height < 3) return bins
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val i = row + x
                val gx = gray[i + 1] - gray[i - 1]
                val gy = gray[i + width] - gray[i - width]
                val magnitude = sqrt((gx * gx + gy * gy).toDouble()).toFloat()
                if (magnitude < EDGE_THRESHOLD) continue
                var angle = Math.toDegrees(Math.atan2(gy.toDouble(), gx.toDouble())).toFloat()
                if (angle < 0) angle += 180f
                val bin = ((angle / 180f) * ORIENTATION_BINS).toInt()
                    .coerceIn(0, ORIENTATION_BINS - 1)
                bins[bin] += magnitude
            }
        }
        val total = bins.sum()
        if (total > 0f) for (i in bins.indices) bins[i] /= total
        return bins
    }

    private fun l2Normalize(values: FloatArray): FloatArray {
        var norm = 0.0
        for (v in values) norm += v * v
        norm = sqrt(norm)
        if (norm == 0.0) return values
        return FloatArray(values.size) { (values[it] / norm).toFloat() }
    }

    private companion object {
        const val ORIENTATION_BINS = 12
        const val EDGE_THRESHOLD = 12f
    }
}

internal fun Context.hasAsset(name: String): Boolean =
    runCatching { assets.open(name).close(); true }.getOrDefault(false)

object PillEmbedderFactory {
    fun create(context: Context): PillEmbedder =
        MediaPipeEmbedder.createOrNull(context) ?: HistogramEmbedder()
}

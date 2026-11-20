package com.pillcheck.vision

/**
 * What one medicine looks like, in the four things that survive a phone photo: a learned
 * embedding, colour, size relative to the other medicines in frame, and shape.
 *
 * Imprints are deliberately absent. In a phone photo an imprint on a small white tablet is a
 * few pixels tall, so OCR on it is a coin flip; the spec says not to rely on it.
 */
data class PillFeatures(
    /** MediaPipe Image Embedder vector, or the fallback descriptor. Unit-length by convention. */
    val embedding: FloatArray,
    /** Normalized Lab histogram, [ImageOps.LAB_HISTOGRAM_SIZE] bins. */
    val labHistogram: FloatArray,
    /** Short side / long side. 1.0 round, ~0.4 capsule. */
    val aspectRatio: Float,
    /** 4*pi*area/perimeter^2. 1.0 circle. */
    val circularity: Float,
    /** Long axis as a fraction of palm width, so distance to the camera cancels out. */
    val relativeSize: Float,
) {
    override fun equals(other: Any?): Boolean =
        other is PillFeatures &&
            embedding.contentEquals(other.embedding) &&
            labHistogram.contentEquals(other.labHistogram) &&
            aspectRatio == other.aspectRatio &&
            circularity == other.circularity &&
            relativeSize == other.relativeSize

    override fun hashCode(): Int {
        var result = embedding.contentHashCode()
        result = 31 * result + labHistogram.contentHashCode()
        result = 31 * result + aspectRatio.hashCode()
        result = 31 * result + circularity.hashCode()
        result = 31 * result + relativeSize.hashCode()
        return result
    }
}

/** One enrolled reference photo of one of their own pills. */
data class PillReference(
    val medId: String,
    val features: PillFeatures,
    /** Half-pill flag from enrollment: shape terms are relaxed for these. */
    val halfPillAllowed: Boolean = false,
)

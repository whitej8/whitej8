package com.pillcheck.vision

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Step 5, the primary identity verdict once a dose time has enough history.
 *
 * The question they are actually answering is "is this the right handful for this dose?", which is
 * an easier question than naming every pill. Three white round tablets cannot be told apart
 * individually, but the *ensemble* -- three white rounds plus one yellow oval, in these size
 * ratios -- is distinctive, so the whole-dose descriptor separates doses that per-pill identity
 * cannot.
 *
 * Only features are kept, never images: the signature is a running mean and variance, so a
 * logged dose contributes to it and is then discarded.
 */
object DoseDescriptor {

    /** How many size ratios are kept. Doses larger than this contribute their biggest pills. */
    const val SIZE_SLOTS = 8

    /**
     * Order-invariant, fixed-length for a given embedder: the mean embedding, the mean colour
     * histogram, the sorted size ratios, the spread of the shape terms, and the count.
     */
    fun of(features: List<PillFeatures>): FloatArray? {
        if (features.isEmpty()) return null
        val embeddingSize = features.first().embedding.size
        if (features.any { it.embedding.size != embeddingSize }) return null

        val embedding = FloatArray(embeddingSize)
        val histogram = FloatArray(ImageOps.LAB_HISTOGRAM_SIZE)
        for (feature in features) {
            for (i in 0 until embeddingSize) embedding[i] += feature.embedding[i]
            if (feature.labHistogram.size == histogram.size) {
                for (i in histogram.indices) histogram[i] += feature.labHistogram[i]
            }
        }
        val n = features.size.toFloat()
        for (i in embedding.indices) embedding[i] /= n
        for (i in histogram.indices) histogram[i] /= n

        val sizes = features.map { it.relativeSize }.sortedDescending()
        val sizeSlots = FloatArray(SIZE_SLOTS) { sizes.getOrElse(it) { 0f } }

        val aspects = features.map { it.aspectRatio }
        val circularities = features.map { it.circularity }

        val out = FloatArray(embeddingSize + histogram.size + SIZE_SLOTS + 5)
        var offset = 0
        embedding.copyInto(out, offset); offset += embedding.size
        histogram.copyInto(out, offset); offset += histogram.size
        sizeSlots.copyInto(out, offset); offset += SIZE_SLOTS
        out[offset++] = aspects.average().toFloat()
        out[offset++] = standardDeviation(aspects)
        out[offset++] = circularities.average().toFloat()
        out[offset++] = standardDeviation(circularities)
        out[offset] = features.size.toFloat()
        return out
    }

    private fun standardDeviation(values: List<Float>): Float {
        if (values.size < 2) return 0f
        val mean = values.average()
        val variance = values.sumOf { (it - mean) * (it - mean) } / (values.size - 1)
        return sqrt(variance).toFloat()
    }
}

/**
 * Running mean and variance of a dose time's descriptor, updated with Welford's method so no
 * past photo or feature vector has to be kept.
 */
data class DoseSignature(
    val slotId: String,
    val mean: FloatArray,
    /** Sum of squared deviations, as Welford accumulates it. */
    val m2: FloatArray,
    val sampleCount: Int,
) {

    /** Below this it is not trusted yet and per-pill identity decides instead. */
    val ready: Boolean get() = sampleCount >= MIN_SAMPLES

    fun updated(descriptor: FloatArray): DoseSignature {
        if (descriptor.size != mean.size) {
            // The embedder changed, so old statistics describe a different space. Start again
            // rather than comparing numbers that no longer mean the same thing.
            return seed(slotId, descriptor)
        }
        val nextCount = sampleCount + 1
        val nextMean = FloatArray(mean.size)
        val nextM2 = FloatArray(m2.size)
        for (i in descriptor.indices) {
            val delta = descriptor[i] - mean[i]
            nextMean[i] = mean[i] + delta / nextCount
            nextM2[i] = m2[i] + delta * (descriptor[i] - nextMean[i])
        }
        return DoseSignature(slotId, nextMean, nextM2, nextCount)
    }

    /**
     * Mean absolute deviation in units of each dimension's own standard deviation, so a
     * dimension that varies a lot between photos (lighting) counts for less than one that does
     * not (how many pills).
     */
    fun distance(descriptor: FloatArray): Float {
        if (descriptor.size != mean.size || sampleCount < 2) return Float.MAX_VALUE
        var sum = 0.0
        for (i in descriptor.indices) {
            val variance = m2[i] / (sampleCount - 1)
            val deviation = sqrt(variance.toDouble()).toFloat().coerceAtLeast(MIN_STD)
            sum += abs(descriptor[i] - mean[i]) / deviation
        }
        return (sum / descriptor.size).toFloat()
    }

    fun matches(descriptor: FloatArray, threshold: Float = MATCH_THRESHOLD): Boolean =
        distance(descriptor) <= threshold

    override fun equals(other: Any?): Boolean =
        other is DoseSignature && other.slotId == slotId && other.sampleCount == sampleCount &&
            other.mean.contentEquals(mean)

    override fun hashCode(): Int = slotId.hashCode() * 31 + sampleCount

    companion object {
        /** The spec's figure: the signature takes over after ten matching photos. */
        const val MIN_SAMPLES = 10

        /** Mean deviation allowed, in standard deviations. */
        const val MATCH_THRESHOLD = 2.5f

        /** Stops a dimension that never varied from dominating the distance. */
        const val MIN_STD = 1e-3f

        fun seed(slotId: String, descriptor: FloatArray): DoseSignature =
            DoseSignature(slotId, descriptor.copyOf(), FloatArray(descriptor.size), 1)

        fun empty(slotId: String): DoseSignature =
            DoseSignature(slotId, FloatArray(0), FloatArray(0), 0)
    }
}

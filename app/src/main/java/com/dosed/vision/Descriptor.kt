package com.dosed.vision

import kotlin.math.abs
import kotlin.math.min
import kotlin.math.sqrt

/**
 * What one pill looks like, as numbers that do not depend on how far away the camera was.
 *
 * **Absolute size is not one of them, and that follows from the spec's own rules.** Nothing asks
 * for a palm any more, and a reference photo is one pill alone on a dark surface at an unknown
 * distance, so there is no scale reference at either end. What is available is the ratio between
 * regions within one frame, and that is a tiebreaker rather than part of the distance (SPEC.md
 * section 5).
 *
 * The consequence has to be stated rather than discovered: two medicines identical in colour and
 * shape but different in size cannot be told apart. That is the lookalike case, and the lookalike
 * mechanism handles it.
 */
data class Descriptor(
    /** Normalised Lab histogram. Weighted high: a phone reads colour far better than an imprint. */
    val colour: DoubleArray,
    /**
     * Short side over long side. 1.0 round, about 0.4 a capsule.
     *
     * From the pill's own box, not the upright one around it. A caplet lying at 45 degrees
     * fills an upright box nearly square, which reads as a round tablet: the shape gate would
     * then strike out the medicine it actually is, and a correct dose would be reported wrong.
     */
    val aspect: Double,
    /** 4πA/P². 1.0 a circle. */
    val circularity: Double,
    /** Long axis as a fraction of the largest region in the same frame. Tiebreaker only. */
    val sizeRatio: Double,
    /**
     * The embedder's vector, L2 normalised, when the model is on the phone.
     *
     * Null is the fallback, and the camera screen says so. A build tested without the model is a
     * test of the fallback, and any conclusion drawn from it is not about this design.
     */
    val embedding: DoubleArray? = null,
) {
    override fun equals(other: Any?): Boolean = this === other
    override fun hashCode(): Int = System.identityHashCode(this)

    companion object {

        /** Lab is split into this many bins per axis. */
        const val BINS = 6

        fun of(
            lab: LabImage,
            region: Segmenter.Region,
            largestLongSide: Int,
            embedding: DoubleArray? = null,
        ): Descriptor = Descriptor(
            colour = histogram(lab, region),
            aspect = OrientedBox.of(region)?.aspect ?: region.aspect,
            circularity = region.circularity,
            sizeRatio = if (largestLongSide <= 0) {
                1.0
            } else {
                region.longSide.toDouble() / largestLongSide
            },
            embedding = embedding?.let(::normalise),
        )

        private fun histogram(lab: LabImage, region: Segmenter.Region): DoubleArray {
            val bins = DoubleArray(BINS * BINS * BINS)
            for (index in region.pixelIndices) {
                val l = bin(lab.l[index], 0.0, 100.0)
                val a = bin(lab.a[index], -80.0, 80.0)
                val b = bin(lab.b[index], -80.0, 80.0)
                bins[(l * BINS * BINS) + (a * BINS) + b]++
            }
            val total = region.pixelIndices.size.toDouble().coerceAtLeast(1.0)
            for (i in bins.indices) bins[i] /= total
            return bins
        }

        private fun bin(value: Double, low: Double, high: Double): Int {
            val scaled = ((value - low) / (high - low) * BINS).toInt()
            return scaled.coerceIn(0, BINS - 1)
        }

        fun normalise(vector: DoubleArray): DoubleArray {
            val length = sqrt(vector.sumOf { it * it })
            if (length == 0.0) return vector
            return DoubleArray(vector.size) { vector[it] / length }
        }
    }
}

/**
 * How far apart two pills look.
 *
 * The weights are the previous build's, renormalised after dropping absolute size. They are
 * starting points: the thresholds they feed were never validated against a real embedder, because
 * there was never one on the phone.
 */
object Distance {

    const val EMBEDDING_WEIGHT = 0.61
    const val COLOUR_WEIGHT = 0.28
    const val ASPECT_WEIGHT = 0.07
    const val CIRCULARITY_WEIGHT = 0.04

    /** At or below this, the region is that medicine. */
    const val CONFIDENT = 0.34

    /**
     * Used **only** for a region the matcher could not properly attempt, and only against
     * medicines this dose expects. This is where "generous about identity" actually lives.
     */
    const val PLAUSIBLE = 0.50

    /** Two medicines whose references are this close cannot be separated. Group them. */
    const val LOOKALIKE = 0.12

    fun between(one: Descriptor, other: Descriptor): Double {
        val colour = histogramDistance(one.colour, other.colour)
        val aspect = abs(one.aspect - other.aspect)
        val circularity = abs(one.circularity - other.circularity)

        val embedding = if (one.embedding != null && other.embedding != null) {
            cosineDistance(one.embedding, other.embedding)
        } else {
            null
        }

        // Without the embedder its weight falls on colour and shape, which cannot separate two
        // white round tablets. That is the fallback, and it is reported as such.
        return if (embedding == null) {
            val total = COLOUR_WEIGHT + ASPECT_WEIGHT + CIRCULARITY_WEIGHT
            ((colour * COLOUR_WEIGHT) + (aspect * ASPECT_WEIGHT) +
                (circularity * CIRCULARITY_WEIGHT)) / total
        } else {
            (embedding * EMBEDDING_WEIGHT) + (colour * COLOUR_WEIGHT) +
                (aspect * ASPECT_WEIGHT) + (circularity * CIRCULARITY_WEIGHT)
        }
    }

    /** One minus the overlap of two normalised histograms: 0 identical, 1 nothing in common. */
    fun histogramDistance(one: DoubleArray, other: DoubleArray): Double {
        var overlap = 0.0
        for (i in one.indices) overlap += min(one[i], other[i])
        return (1.0 - overlap).coerceIn(0.0, 1.0)
    }

    fun cosineDistance(one: DoubleArray, other: DoubleArray): Double {
        var dot = 0.0
        for (i in one.indices) dot += one[i] * other[i]
        return ((1.0 - dot) / 2.0).coerceIn(0.0, 1.0)
    }
}

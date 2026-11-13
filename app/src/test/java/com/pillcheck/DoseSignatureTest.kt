package com.pillcheck

import com.pillcheck.vision.DoseDescriptor
import com.pillcheck.vision.DoseSignature
import com.pillcheck.vision.ImageOps
import com.pillcheck.vision.PillFeatures
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class DoseSignatureTest {

    private fun features(seed: Int, size: Float = 1f, jitter: Float = 0f): PillFeatures {
        val embedding = FloatArray(8) { if (it == seed % 8) 1f + jitter else 0.02f }
        val histogram = FloatArray(ImageOps.LAB_HISTOGRAM_SIZE)
        histogram[seed % histogram.size] = 1f
        return PillFeatures(embedding, histogram, 1f, 0.9f, size + jitter)
    }

    /** Three indistinguishable white tablets plus one distinctive oval. */
    private fun morningDose(jitter: Float = 0f) = listOf(
        features(1, 1.0f, jitter),
        features(1, 1.0f, jitter),
        features(1, 1.0f, jitter),
        features(5, 1.6f, jitter),
    )

    private fun eveningDose(jitter: Float = 0f) = listOf(
        features(1, 1.0f, jitter),
        features(1, 1.0f, jitter),
    )

    @Test
    fun `a descriptor is order-invariant`() {
        val a = DoseDescriptor.of(morningDose())!!
        val b = DoseDescriptor.of(morningDose().reversed())!!
        assertTrue(a.contentEquals(b))
    }

    @Test
    fun `a descriptor needs at least one pill and a consistent embedding size`() {
        assertNull(DoseDescriptor.of(emptyList()))
        val mixed = listOf(
            features(1),
            PillFeatures(FloatArray(4), FloatArray(ImageOps.LAB_HISTOGRAM_SIZE), 1f, 1f, 1f),
        )
        assertNull(DoseDescriptor.of(mixed))
    }

    @Test
    fun `the descriptor records how many pills were in the dose`() {
        val four = DoseDescriptor.of(morningDose())!!
        val two = DoseDescriptor.of(eveningDose())!!
        assertEquals(4f, four.last(), 0.001f)
        assertEquals(2f, two.last(), 0.001f)
    }

    @Test
    fun `a signature is not trusted until ten matching photos`() {
        var signature = DoseSignature.empty("morning")
        assertFalse(signature.ready)
        val random = Random(3)
        repeat(9) {
            signature = fold(signature, morningDose(random.nextFloat() * 0.02f))
            assertFalse("ready after ${signature.sampleCount}", signature.ready)
        }
        signature = fold(signature, morningDose(0.01f))
        assertTrue(signature.ready)
        assertEquals(10, signature.sampleCount)
    }

    @Test
    fun `the right handful matches and the wrong one does not`() {
        var signature = DoseSignature.empty("morning")
        val random = Random(11)
        repeat(12) { signature = fold(signature, morningDose(random.nextFloat() * 0.03f)) }

        assertTrue(signature.matches(DoseDescriptor.of(morningDose(0.01f))!!))
        // The evening handful is two pills, not four: clearly a different dose.
        assertFalse(signature.matches(DoseDescriptor.of(eveningDose(0.01f))!!))
    }

    @Test
    fun `a changed embedder resets rather than comparing different spaces`() {
        var signature = DoseSignature.empty("morning")
        repeat(11) { signature = fold(signature, morningDose(0.01f)) }
        assertTrue(signature.ready)

        val longer = listOf(
            PillFeatures(FloatArray(32) { 0.1f }, FloatArray(ImageOps.LAB_HISTOGRAM_SIZE), 1f, 1f, 1f),
        )
        val reseeded = signature.updated(DoseDescriptor.of(longer)!!)
        assertEquals(1, reseeded.sampleCount)
        assertFalse(reseeded.ready)
    }

    @Test
    fun `distance is unusable until there are at least two samples`() {
        val seeded = DoseSignature.seed("morning", DoseDescriptor.of(morningDose())!!)
        assertEquals(Float.MAX_VALUE, seeded.distance(DoseDescriptor.of(morningDose())!!), 0f)
    }

    private fun fold(signature: DoseSignature, features: List<PillFeatures>): DoseSignature {
        val descriptor = DoseDescriptor.of(features)!!
        return if (signature.sampleCount == 0) {
            DoseSignature.seed(signature.slotId, descriptor)
        } else {
            signature.updated(descriptor)
        }
    }
}

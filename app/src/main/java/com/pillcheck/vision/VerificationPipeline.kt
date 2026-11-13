package com.pillcheck.vision

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.pillcheck.data.repo.MedicationRepository
import com.pillcheck.domain.DoseItem
import com.pillcheck.domain.PillMatchDetail
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

/**
 * The whole on-device check, in the order the spec lays out:
 *
 *  1. quality gate (blur, exposure, palm present)
 *  2. find pills -- fine-tuned detector if one is bundled, colour/contour segmentation otherwise
 *  3. identify each pill -- embedding + Lab colour + relative size + shape, nearest neighbour
 *     against her own references with a distance threshold
 *  4. compare counts against what the slot expects
 *  5. optional second opinion, on Mismatch or Can't tell only
 *
 * Target is under three seconds, which is why everything runs on a 720 px copy rather than the
 * full-resolution capture.
 */
class VerificationPipeline(
    private val context: Context,
    private val medications: MedicationRepository,
    private val secondOpinion: SecondOpinion = SecondOpinion.unavailable,
) {

    private val qualityGate = QualityGate()
    private val segmenter = PillSegmenter()
    private val embedder: PillEmbedder by lazy { PillEmbedderFactory.create(context) }
    private val detector: PillDetector? by lazy { PillDetector.createOrNull(context) }

    data class Result(
        val verdict: PillMatcher.Verdict,
        val details: List<PillMatchDetail>,
        val detectedCount: Int,
        val expectedCount: Int,
        val quality: QualityGate.Result,
        val retakeMessage: String?,
        val elapsedMillis: Long,
        val usedDetector: Boolean,
        val embedderName: String,
        val secondOpinion: SecondOpinion.Review? = null,
    )

    sealed interface EnrollmentCapture {
        data class Success(val features: PillFeatures) : EnrollmentCapture
        data class Rejected(val message: String) : EnrollmentCapture
    }

    suspend fun verify(
        source: Bitmap,
        expectedItems: List<DoseItem>,
        allowSecondOpinion: Boolean = true,
    ): Result = withContext(Dispatchers.Default) {
        val started = System.currentTimeMillis()
        val bitmap = downscale(source)
        val width = bitmap.width
        val height = bitmap.height
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

        val expectedCount = expectedItems.sumOf { it.qty }
        val quality = qualityGate.check(pixels, width, height)
        if (!quality.passed) {
            return@withContext Result(
                verdict = PillMatcher.Verdict.CANT_TELL,
                details = emptyList(),
                detectedCount = 0,
                expectedCount = expectedCount,
                quality = quality,
                retakeMessage = quality.reason?.message,
                elapsedMillis = System.currentTimeMillis() - started,
                usedDetector = false,
                embedderName = embedder.name,
            )
        }

        val segmentation = segmenter.segment(pixels, width, height)
            ?: return@withContext Result(
                verdict = PillMatcher.Verdict.CANT_TELL,
                details = emptyList(),
                detectedCount = 0,
                expectedCount = expectedCount,
                quality = quality,
                retakeMessage = QualityGate.Reason.NO_PALM.message,
                elapsedMillis = System.currentTimeMillis() - started,
                usedDetector = false,
                embedderName = embedder.name,
            )

        val skin = ImageOps.skinMask(pixels)
        val detectorBoxes = detector?.detect(bitmap).orEmpty()
        val usedDetector = detectorBoxes.isNotEmpty()
        val regions = if (usedDetector) detectorBoxes else segmentation.pills.map { it.box }

        val references = medications.references()
        val medicationList = medications.medications()
        val halfPillMeds = medicationList.filter { it.halfPillAllowed }.map { it.id }.toSet()
        val enrichedReferences = references.map { reference ->
            reference.copy(halfPillAllowed = reference.medId in halfPillMeds)
        }
        val namesById = medicationList.associate { it.id to it.display }

        val identifications = regions.mapNotNull { box ->
            val features = featuresFor(bitmap, pixels, skin, box, segmentation.palmWidth)
                ?: return@mapNotNull null
            PillMatcher.identify(features, enrichedReferences)
        }

        val expectations = expectedItems.map { item ->
            PillMatcher.Expectation(
                medId = item.medId,
                qty = item.qty,
                name = namesById[item.medId],
                halfPillAllowed = item.medId in halfPillMeds,
            )
        }

        val outcome = PillMatcher.compare(
            expected = expectations,
            identifications = identifications,
            lookalikeGroups = medications.lookalikeGroups(),
            lowConfidence = segmentation.overlappingSuspected || enrichedReferences.isEmpty(),
        )

        val retakeMessage = when {
            segmentation.overlappingSuspected ->
                "Pills look like they're touching — spread them out and retake"
            enrichedReferences.isEmpty() ->
                "No enrolled pills to compare against yet"
            outcome.ambiguousCount > 0 ->
                "Couldn't tell two of your pills apart — retake in better light"
            else -> null
        }

        // Step 5. Mismatch or Can't tell only, and only in the foreground.
        val review = if (
            allowSecondOpinion &&
            outcome.verdict != PillMatcher.Verdict.VERIFIED &&
            secondOpinion.isAvailable()
        ) {
            runCatching {
                secondOpinion.review(
                    photo = bitmap,
                    expectedDescription = describeExpected(expectations),
                    observedDescription = describeOutcome(outcome),
                )
            }.onFailure { Log.w(TAG, "second opinion failed", it) }.getOrNull()
        } else {
            null
        }

        Result(
            verdict = outcome.verdict,
            details = outcome.details,
            detectedCount = regions.size,
            expectedCount = expectedCount,
            quality = quality,
            retakeMessage = retakeMessage,
            elapsedMillis = System.currentTimeMillis() - started,
            usedDetector = usedDetector,
            embedderName = embedder.name,
            secondOpinion = review,
        )
    }

    /** Enrollment: one pill in her palm, 8 to 10 times, both sides, mixed lighting. */
    suspend fun captureEnrollment(source: Bitmap): EnrollmentCapture =
        withContext(Dispatchers.Default) {
            val bitmap = downscale(source)
            val width = bitmap.width
            val height = bitmap.height
            val pixels = IntArray(width * height)
            bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

            val quality = qualityGate.check(pixels, width, height)
            if (!quality.passed) {
                return@withContext EnrollmentCapture.Rejected(
                    quality.reason?.message ?: "Try that again",
                )
            }
            val segmentation = segmenter.segment(pixels, width, height)
                ?: return@withContext EnrollmentCapture.Rejected(
                    QualityGate.Reason.NO_PALM.message,
                )
            val pill = segmentation.pills.firstOrNull()
                ?: return@withContext EnrollmentCapture.Rejected(
                    "No pill found in your palm — one pill at a time",
                )
            if (segmentation.pills.size > 1) {
                return@withContext EnrollmentCapture.Rejected(
                    "More than one pill in frame — enroll one at a time",
                )
            }
            val skin = ImageOps.skinMask(pixels)
            val features = featuresFor(bitmap, pixels, skin, pill.box, segmentation.palmWidth)
                ?: return@withContext EnrollmentCapture.Rejected("Couldn't read that pill")
            EnrollmentCapture.Success(features)
        }

    /**
     * Runs after every enrollment. Any pair it cannot separate is recorded so the Meds screen can
     * say: "These two look alike; only the total count will be checked for them."
     */
    suspend fun refreshLookalikes() {
        val medicationList = medications.medications()
        val halfPillMeds = medicationList.filter { it.halfPillAllowed }.map { it.id }.toSet()
        val references = medications.references().map {
            it.copy(halfPillAllowed = it.medId in halfPillMeds)
        }
        medications.replaceLookalikes(PillMatcher.findLookalikes(references))
    }

    /**
     * Features for one pill region. Colour and shape come from the non-skin pixels inside the
     * box -- not the whole box -- so the ring of palm around the pill does not wash the colour
     * out. The embedding is taken from the crop, which is what the model expects.
     */
    private fun featuresFor(
        bitmap: Bitmap,
        pixels: IntArray,
        skin: BooleanArray,
        box: ImageOps.Box,
        palmWidth: Int,
    ): PillFeatures? {
        if (box.width < 4 || box.height < 4 || palmWidth <= 0) return null
        val width = bitmap.width
        val indices = ArrayList<Int>(box.area)
        for (y in box.top..box.bottom) {
            val row = y * width
            for (x in box.left..box.right) {
                val i = row + x
                if (i in skin.indices && !skin[i]) indices += i
            }
        }
        if (indices.size < 16) return null
        val mask = BooleanArray(pixels.size)
        indices.forEach { mask[it] = true }
        val component = ImageOps.connectedComponents(mask, width, bitmap.height, 16)
            .firstOrNull() ?: return null

        val crop = runCatching {
            Bitmap.createBitmap(bitmap, box.left, box.top, box.width, box.height)
        }.getOrNull() ?: return null

        val embedding = runCatching { embedder.embed(crop) }
            .onFailure { Log.w(TAG, "embed failed", it) }
            .getOrDefault(FloatArray(0))

        return PillFeatures(
            embedding = embedding,
            labHistogram = ImageOps.labHistogram(pixels, component.pixels),
            aspectRatio = component.aspectRatio,
            circularity = component.circularity,
            relativeSize = max(box.width, box.height).toFloat() / palmWidth.toFloat(),
        )
    }

    private fun describeExpected(expectations: List<PillMatcher.Expectation>): String =
        expectations.joinToString(", ") { "${it.qty} x ${it.name ?: it.medId}" }

    private fun describeOutcome(outcome: PillMatcher.Outcome): String =
        outcome.details.joinToString(", ") {
            "${it.medName ?: "pill"}: expected ${it.expected}, saw ${it.detected}"
        }

    private fun downscale(source: Bitmap): Bitmap {
        val longEdge = max(source.width, source.height)
        if (longEdge <= WORKING_LONG_EDGE) return source
        val scale = WORKING_LONG_EDGE.toFloat() / longEdge
        return Bitmap.createScaledBitmap(
            source,
            (source.width * scale).toInt().coerceAtLeast(1),
            (source.height * scale).toInt().coerceAtLeast(1),
            true,
        )
    }

    private companion object {
        const val TAG = "VerificationPipeline"
        const val WORKING_LONG_EDGE = 720
    }
}

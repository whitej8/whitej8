package com.pillcheck.vision

import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import com.pillcheck.data.repo.MedicationRepository
import com.pillcheck.domain.ExpectedDose
import com.pillcheck.domain.MedicineType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.max

/**
 * The whole on-device check, in the spec's order:
 *
 *  1. exposure and glare
 *  2. blur
 *  3. find medicines (trained detector if one is bundled, segmentation otherwise)
 *  4. count check -- always applies
 *  5. dose signature, the primary identity verdict once the dose time has 10 matching photos
 *  6. per-pill identity, best-effort
 *
 * The photo is never written anywhere. It arrives as a bitmap, is checked, and the caller drops
 * it; only features survive, and only as a running mean inside a [DoseSignature].
 *
 * Target is under three seconds, which is why everything runs on a 720 px copy.
 */
class VerificationPipeline(
    private val context: Context,
    private val medications: MedicationRepository,
) {

    private val qualityGate = QualityGate()
    private val segmenter = MedicineSegmenter()
    private val grid = OrganizerGrid(segmenter)
    private val embedder: PillEmbedder by lazy { PillEmbedderFactory.create(context) }
    private val detector: PillDetector? by lazy { PillDetector.createOrNull(context) }

    sealed interface Result {
        val message: String?
        val elapsedMillis: Long

        /** Image quality. Does not count toward the two-wrong-photos text. */
        data class Quality(
            val reason: QualityGate.Reason,
            override val elapsedMillis: Long,
        ) : Result {
            override val message: String get() = reason.message
        }

        /** Medicines in contact. Also not a wrong-medicine photo. */
        data class Touching(override val elapsedMillis: Long) : Result {
            override val message: String get() = CheckMessages.TOUCHING
        }

        data class Checked(
            val comparison: PillMatcher.Comparison,
            override val message: String?,
            /** Folded into the dose signature when this is a match. */
            val descriptor: FloatArray?,
            val signatureConsulted: Boolean,
            val usedDetector: Boolean,
            val embedderName: String,
            override val elapsedMillis: Long,
        ) : Result {
            val matched: Boolean get() = comparison.kind == PillMatcher.Kind.MATCH

            override fun equals(other: Any?) =
                other is Checked && other.comparison == comparison
            override fun hashCode(): Int = comparison.hashCode()
        }
    }

    sealed interface EnrollmentCapture {
        data class Success(val features: PillFeatures) : EnrollmentCapture
        data class Rejected(val message: String) : EnrollmentCapture
    }

    /**
     * @param signature the learned signature for this dose time, or null if there is none yet
     */
    suspend fun verifyDose(
        source: Bitmap,
        expectation: ExpectedDose.Expectation,
        signature: DoseSignature?,
    ): Result = withContext(Dispatchers.Default) {
        val started = System.currentTimeMillis()
        val frame = Frame.from(source)

        val quality = qualityGate.check(frame.pixels, frame.width, frame.height)
        if (!quality.passed) {
            return@withContext Result.Quality(quality.reason!!, elapsed(started))
        }

        val segmentation = segmenter.segment(
            pixels = frame.pixels,
            width = frame.width,
            height = frame.height,
            expectedCount = expectation.totalCount,
        )
        if (segmentation.touchingSuspected) {
            return@withContext Result.Touching(elapsed(started))
        }

        val detectorBoxes = detector?.detect(frame.bitmap).orEmpty()
        val usedDetector = detectorBoxes.isNotEmpty()
        val boxes = if (usedDetector) detectorBoxes else segmentation.items.map { it.box }

        val medicationList = medications.medications()
        val namesById = medicationList.associate { it.id to it.display }
        val references = medications.references()
        val expectations = expectation.lines.map { line ->
            PillMatcher.Expectation(
                medId = line.medId,
                count = line.count,
                name = line.name,
                halfPill = medicationList.firstOrNull { it.id == line.medId }?.type ==
                    MedicineType.HALF_PILL,
            )
        }

        // Step 4: the count check always applies, even with nothing enrolled.
        if (references.isEmpty()) {
            val comparison = PillMatcher.compareCountsOnly(expectations, boxes.size)
            return@withContext Result.Checked(
                comparison = comparison,
                message = CheckMessages.forComparison(comparison, namesById),
                descriptor = null,
                signatureConsulted = false,
                usedDetector = usedDetector,
                embedderName = embedder.name,
                elapsedMillis = elapsed(started),
            )
        }

        val features = featuresFor(frame, boxes, segmentation)
        val identifications = features.map { PillMatcher.identify(it, references) }
        var comparison = PillMatcher.compare(
            expected = expectations,
            identifications = identifications,
            lookalikeGroups = medications.lookalikeGroups(),
        )

        val descriptor = DoseDescriptor.of(features)

        // Step 5. The ensemble is the primary identity verdict: it separates doses that per-pill
        // identity cannot, because three indistinguishable white tablets plus one yellow oval is
        // still a distinctive handful. It only overrides identity, never the count check.
        var signatureConsulted = false
        if (signature != null && signature.ready && descriptor != null) {
            signatureConsulted = true
            val countsAgree = comparison.kind == PillMatcher.Kind.MATCH ||
                (
                    comparison.foundTotal == comparison.expectedTotal &&
                        comparison.kind.isWrongMedicine
                    )
            if (countsAgree) {
                comparison = if (signature.matches(descriptor)) {
                    comparison.copy(kind = PillMatcher.Kind.MATCH)
                } else {
                    comparison.copy(kind = PillMatcher.Kind.WRONG_MEDICINE)
                }
            }
        }

        Result.Checked(
            comparison = comparison,
            message = CheckMessages.forComparison(comparison, namesById),
            descriptor = descriptor,
            signatureConsulted = signatureConsulted,
            usedDetector = usedDetector,
            embedderName = embedder.name,
            elapsedMillis = elapsed(started),
        )
    }

    /** Enrollment: one photo of one medicine, which later dose checks are compared against. */
    suspend fun captureEnrollment(source: Bitmap): EnrollmentCapture =
        withContext(Dispatchers.Default) {
            val frame = Frame.from(source)
            val quality = qualityGate.check(frame.pixels, frame.width, frame.height)
            if (!quality.passed) {
                return@withContext EnrollmentCapture.Rejected(quality.reason!!.message)
            }
            val segmentation = segmenter.segment(
                frame.pixels,
                frame.width,
                frame.height,
                expectedCount = 1,
            )
            // Glare splitting one tablet into two bright regions, a score line, a shadow, a
            // crumb on the counter: each of those is a second region, and refusing the photo
            // over it failed enrolment on pictures that were perfectly good. The frame is known
            // to hold one medicine, so take the biggest region and get on with it.
            val largest = segmentation.items.maxByOrNull { it.area }
                ?: return@withContext EnrollmentCapture.Rejected(CheckMessages.NOTHING_FOUND)

            val features = featuresFor(frame, listOf(largest.box), segmentation)
                .firstOrNull()
                ?: return@withContext EnrollmentCapture.Rejected("Couldn't read that one.")
            EnrollmentCapture.Success(features)
        }

    /** Any pair the matcher cannot separate gets a count check instead of identity. */
    suspend fun refreshLookalikes() {
        medications.replaceLookalikes(PillMatcher.findLookalikes(medications.references()))
    }

    // ---------------------------------------------------------------- organizer fill mode

    data class CompartmentResult(
        val dayIndex: Int,
        val slotIndex: Int,
        val slotId: String?,
        /** "Tue PM" */
        val label: String,
        val comparison: PillMatcher.Comparison?,
        val message: String?,
    ) {
        val ok: Boolean get() = comparison?.kind == PillMatcher.Kind.MATCH
    }

    sealed interface FillResult {
        data class Quality(val reason: QualityGate.Reason) : FillResult {
            val message: String get() = reason.message
        }

        /** One photo could not resolve the grid, so fall back to one photo per day. */
        data class NeedsPerDay(val message: String) : FillResult

        data class Checked(val compartments: List<CompartmentResult>) : FillResult {
            val allOk: Boolean get() = compartments.isNotEmpty() && compartments.all { it.ok }
            val problems: List<CompartmentResult> get() = compartments.filterNot { it.ok }
        }
    }

    /**
     * Fill mode: find the compartment grid, flatten it, then run steps 1, 2, 4 and 6 per
     * compartment against that compartment's dose.
     *
     * @param days compartments along the day axis of this photo (all 7, or 1 in per-day fallback)
     * @param labelFor human label for a compartment, e.g. "Tue PM"
     * @param expectationFor what that compartment should contain
     */
    suspend fun verifyFill(
        source: Bitmap,
        days: Int,
        slotsPerDay: Int,
        labelFor: (dayIndex: Int, slotIndex: Int) -> String,
        expectationFor: (dayIndex: Int, slotIndex: Int) -> Pair<String, List<PillMatcher.Expectation>>?,
    ): FillResult = withContext(Dispatchers.Default) {
        val frame = Frame.from(source, FILL_LONG_EDGE)
        val quality = qualityGate.check(frame.pixels, frame.width, frame.height)
        if (!quality.passed) return@withContext FillResult.Quality(quality.reason!!)

        val detection = grid.detect(frame.pixels, frame.width, frame.height, days, slotsPerDay)
            ?: return@withContext FillResult.NeedsPerDay(
                "Couldn't see the whole organizer. Try one photo per day instead.",
            )

        val references = medications.references()
        val namesById = medications.medications().associate { it.id to it.display }
        val lookalikes = medications.lookalikeGroups()

        val results = detection.cells.map { cell ->
            val label = labelFor(cell.dayIndex, cell.slotIndex)
            val expectation = expectationFor(cell.dayIndex, cell.slotIndex)
            if (expectation == null) {
                return@map CompartmentResult(
                    cell.dayIndex, cell.slotIndex, null, label, null, null,
                )
            }
            val (slotId, expected) = expectation
            val cellPixels = crop(detection.pixels, detection.width, cell.box)
            val cellWidth = cell.box.width
            val cellHeight = cell.box.height
            val cellSegmentation = segmenter.segment(
                pixels = cellPixels,
                width = cellWidth,
                height = cellHeight,
                expectedCount = expected.sumOf { it.count },
            )
            val boxes = cellSegmentation.items.map { it.box }

            val comparison = if (references.isEmpty()) {
                PillMatcher.compareCountsOnly(expected, boxes.size)
            } else {
                val cellFrame = Frame(
                    bitmap = toBitmap(cellPixels, cellWidth, cellHeight),
                    pixels = cellPixels,
                    width = cellWidth,
                    height = cellHeight,
                )
                val cellFeatures = featuresFor(cellFrame, boxes, cellSegmentation)
                PillMatcher.compare(
                    expected = expected,
                    identifications = cellFeatures.map { PillMatcher.identify(it, references) },
                    lookalikeGroups = lookalikes,
                )
            }
            CompartmentResult(
                dayIndex = cell.dayIndex,
                slotIndex = cell.slotIndex,
                slotId = slotId,
                label = label,
                comparison = comparison,
                message = CheckMessages.forComparison(comparison, namesById)
                    ?.let { "$label: $it" },
            )
        }

        // Too many compartments unreadable: ask for one photo per day rather than guessing.
        val resolved = results.count { it.comparison != null }
        if (resolved < results.size / 2) {
            return@withContext FillResult.NeedsPerDay(
                "Couldn't read enough compartments. Try one photo per day instead.",
            )
        }
        FillResult.Checked(results)
    }

    // ---------------------------------------------------------------- internals

    private class Frame(
        val bitmap: Bitmap,
        val pixels: IntArray,
        val width: Int,
        val height: Int,
    ) {
        companion object {
            fun from(source: Bitmap, longEdge: Int = WORKING_LONG_EDGE): Frame {
                val scaled = downscale(source, longEdge)
                val pixels = IntArray(scaled.width * scaled.height)
                scaled.getPixels(pixels, 0, scaled.width, 0, 0, scaled.width, scaled.height)
                return Frame(scaled, pixels, scaled.width, scaled.height)
            }
        }
    }

    /**
     * Features for each medicine in the frame. Colour and shape come from the pixels that
     * actually differ from the surface, not the whole box, so the ring of counter around a
     * tablet does not wash its colour out.
     */
    private fun featuresFor(
        frame: Frame,
        boxes: List<ImageOps.Box>,
        segmentation: MedicineSegmenter.Segmentation,
    ): List<PillFeatures> {
        if (boxes.isEmpty()) return emptyList()
        val axes = boxes.map { max(it.width, it.height).toFloat() }
        val median = axes.sorted()[axes.size / 2].takeIf { it > 0f } ?: 1f

        return boxes.mapIndexedNotNull { index, box ->
            if (box.width < 4 || box.height < 4) return@mapIndexedNotNull null
            val indices = ArrayList<Int>(box.area)
            for (y in box.top..box.bottom) {
                if (y < 0 || y >= frame.height) continue
                val row = y * frame.width
                for (x in box.left..box.right) {
                    if (x < 0 || x >= frame.width) continue
                    val i = row + x
                    val p = frame.pixels[i]
                    val lab = ImageOps.rgbToLab((p shr 16) and 0xFF, (p shr 8) and 0xFF, p and 0xFF)
                    if (ImageOps.deltaE(lab, segmentation.backgroundLab) >
                        MedicineSegmenter.FOREGROUND_DELTA_E
                    ) {
                        indices += i
                    }
                }
            }
            if (indices.size < 16) return@mapIndexedNotNull null

            val crop = runCatching {
                Bitmap.createBitmap(frame.bitmap, box.left, box.top, box.width, box.height)
            }.getOrNull() ?: return@mapIndexedNotNull null

            val embedding = runCatching { embedder.embed(crop) }
                .onFailure { Log.w(TAG, "embed failed", it) }
                .getOrDefault(FloatArray(0))

            val blob = segmentation.items.getOrNull(index)
            PillFeatures(
                embedding = embedding,
                labHistogram = ImageOps.labHistogram(frame.pixels, indices.toIntArray()),
                aspectRatio = blob?.aspectRatio
                    ?: (minOf(box.width, box.height).toFloat() / max(box.width, box.height)),
                circularity = blob?.circularity ?: 0.8f,
                relativeSize = axes[index] / median,
            )
        }
    }

    private fun crop(pixels: IntArray, width: Int, box: ImageOps.Box): IntArray {
        val out = IntArray(box.width * box.height)
        for (y in 0 until box.height) {
            val source = (box.top + y) * width + box.left
            System.arraycopy(pixels, source, out, y * box.width, box.width)
        }
        return out
    }

    private fun toBitmap(pixels: IntArray, width: Int, height: Int): Bitmap =
        Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)

    private fun elapsed(started: Long): Long = System.currentTimeMillis() - started

    companion object {
        private const val TAG = "VerificationPipeline"
        const val WORKING_LONG_EDGE = 720

        /** The fill photo holds a whole organizer, so it keeps more detail. */
        const val FILL_LONG_EDGE = 1280

        private fun downscale(source: Bitmap, longEdge: Int): Bitmap {
            val current = max(source.width, source.height)
            if (current <= longEdge) return source
            val scale = longEdge.toFloat() / current
            return Bitmap.createScaledBitmap(
                source,
                (source.width * scale).toInt().coerceAtLeast(1),
                (source.height * scale).toInt().coerceAtLeast(1),
                true,
            )
        }
    }
}

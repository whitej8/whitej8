package com.dosed.ui.screens

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dosed.DosedApp
import com.dosed.data.db.entities.MedReferenceEntity
import com.dosed.domain.MedicationForm
import com.dosed.domain.ReferenceFace
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.dosed.ui.dose.toPixels
import com.dosed.vision.CaptureGate
import com.dosed.vision.Descriptor
import com.dosed.vision.Distance
import com.dosed.vision.FaceCheck
import com.dosed.vision.LabImage
import com.dosed.vision.Segmenter
import com.dosed.vision.SizeReference
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlinx.coroutines.launch

/**
 * The walkthrough that asks for the photographs the check matches against.
 *
 * It is walked, one medicine at a time, with a success step and an automatic advance to the next:
 * not a list to keep revisiting. There are no counts anywhere in it, never "1 of 10", because
 * that implies a target out of a number that means nothing (SPEC.md section 9).
 *
 * It is also where a medicine stops being checked. Nothing is sorted into groups by hand: saying
 * "this is not something to photograph" here is what moves an inhaler out of what the camera
 * looks for, and it is one step rather than a setting to find.
 */
class ReferenceWizardViewModel(private val app: DosedApp) : ViewModel() {

    data class Step(
        val medicineId: Long,
        val name: String,
        val strength: String,
        val form: MedicationForm,
        val face: ReferenceFace,
        /** True once the front is done, which is the only thing that changes the wording. */
        val second: Boolean,
        /**
         * Why this second photograph is wanted, in the person's terms.
         *
         * It is shown here rather than on the feedback after the first one, which advances by
         * itself and would flash past. A second photograph asked for with no reason given is the
         * thing that makes a walkthrough feel arbitrary.
         */
        val because: String? = null,
        /**
         * The card or the coin they said they were using, or null until they say.
         *
         * Asked on this screen rather than the one before it (user, 2026-12-05): the screen
         * before is about fetching the bottles, and this is the screen that sends them to the
         * camera. Asked once and then carried, so a second medicine shows the answer rather
         * than asking again.
         */
        val reference: SizeReference? = null,
    ) {
        val instruction: String
            get() = form.referenceWording(second, reference?.label ?: "card or coin")

        /** The one-pill way of doing the same thing, where the form has one. */
        val alternative: String? get() = form.referenceAlternative(second)
    }

    sealed interface State {
        data object Loading : State

        /**
         * Why any of this is happening, before the first camera prompt.
         *
         * Being asked for a photograph, or for the camera, with no idea what it is for is the
         * complaint this answers: the walkthrough opened straight onto a permission dialog
         * (user, 2026-12-03). It also says to fetch the bottles, because somebody halfway
         * through a walkthrough with the pills in another room will abandon it.
         */
        data class Why(val medicines: List<String>) : State

        data class Asking(val step: Step) : State

        /** Every medicine in a dose has what the check needs. */
        data object Finished : State
    }

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state.asStateFlow()

    private var queue: List<Long> = emptyList()

    /** What the pills are being measured against, named on the first camera prompt. */
    private var reference: SizeReference? = null

    /** Why the medicine being asked for a second photograph needs one, and which one it is. */
    private var reason: String? = null
    private var reasonFor: Long? = null

    init {
        viewModelScope.launch {
            val owed = app.database.medicines().needingReferences().first()
            _state.value = if (owed.isEmpty()) {
                State.Finished
            } else {
                State.Why(owed.map { "${it.name} ${it.strength}".trim() })
            }
        }
    }

    /** The card or the coin they are about to put down, as they named it. */
    fun choose(value: SizeReference) {
        reference = value
        val asking = _state.value as? State.Asking ?: return
        _state.value = asking.copy(step = asking.step.copy(reference = value))
    }

    /** The person has read what it is for and fetched the bottles. */
    fun begin() {
        viewModelScope.launch { advance() }
    }

    /**
     * The medicines still owed a photograph: in a dose, still checked, and missing a face. A
     * medicine that is not something to photograph has already left this queue.
     */
    private suspend fun advance() {
        val owed = app.database.medicines().needingReferences().first()
        queue = owed.map { it.id }
        val next = owed.firstOrNull()
        if (next == null) {
            _state.value = State.Finished
            return
        }
        val faces = app.database.medicines().referenceList(next.id).map { it.face }
        val face = ReferenceFace.entries.first { it !in faces }
        val second = ReferenceFace.FRONT in faces
        _state.value = State.Asking(
            Step(
                medicineId = next.id,
                name = next.name,
                strength = next.strength,
                form = next.form,
                face = face,
                second = second,
                because = reason.takeIf { second && reasonFor == next.id },
                reference = reference,
            ),
        )
    }

    fun photoUri(step: Step): Uri = app.photos.referenceUri(step.medicineId, step.face)

    /** Where the in-app camera writes, which is straight into the file the check will read. */
    fun photoFile(step: Step): File = app.photos.referenceFile(step.medicineId, step.face)

    /**
     * Retaking replaces: one face of one shape of one medicine is one row and one file.
     *
     * @param widthMm the pill measured against a card in the same photograph, or null when there
     *   was no card in it. Null means this medicine's size is not on record and no size check can
     *   be made against it, which the dose screen reports rather than passing over.
     */
    fun took(step: Step, widthMm: Double? = null, lengthMm: Double? = null) {
        viewModelScope.launch {
            val bothFaces = step.face == ReferenceFace.FRONT && splitFaces(step.medicineId)
            app.database.medicines().putReference(
                MedReferenceEntity(
                    medicationId = step.medicineId,
                    face = step.face,
                    path = app.photos.referenceFile(step.medicineId, step.face).absolutePath,
                    capturedAtUtcMillis = System.currentTimeMillis(),
                    widthMm = widthMm,
                    lengthMm = lengthMm,
                ),
            )
            if (bothFaces) {
                // Both sides are on record, so there is nothing to ask for and nothing to judge:
                // the question judge() answers is only ever "is one photograph enough".
                app.database.medicines().putReference(
                    MedReferenceEntity(
                        medicationId = step.medicineId,
                        face = ReferenceFace.BACK,
                        path = app.photos.referenceFile(
                            step.medicineId,
                            ReferenceFace.BACK,
                        ).absolutePath,
                        capturedAtUtcMillis = System.currentTimeMillis(),
                        widthMm = widthMm,
                        lengthMm = lengthMm,
                    ),
                )
                app.database.medicines().setNeedsBackFace(id = step.medicineId, needed = false)
                reason = null
                reasonFor = null
                advance()
                return@launch
            }
            // Only the front is judged. Once the back has been asked for and taken, there is
            // nothing left to decide.
            val verdict = if (step.face == ReferenceFace.FRONT) judge(step.medicineId) else null
            app.database.medicines().setNeedsBackFace(
                id = step.medicineId,
                needed = verdict is FaceCheck.Verdict.TurnItOver,
            )
            reason = (verdict as? FaceCheck.Verdict.TurnItOver)?.because
            reasonFor = step.medicineId.takeIf { reason != null }
            advance()
        }
    }

    /**
     * Two pills in one photograph, cut into the two faces.
     *
     * The instruction asks for two pills, one each way up, so both sides are photographed at
     * once rather than in two rounds with the pill turned over in between (user, 2026-12-04).
     * There is one file per face and one region described per file, so the photograph is cut in
     * two: the left pill becomes the front, the right one the back. The card is cut away with
     * the rest, which costs nothing, because the pill was measured against it while the shutter
     * was being pressed and the millimetres are already on the row.
     *
     * Returns false whenever it cannot see two pills, and the walkthrough then asks for the
     * second side the way it always did. Nobody is told off for putting one pill down.
     */
    private suspend fun splitFaces(medicineId: Long): Boolean = withContext(Dispatchers.Default) {
        val file = app.photos.referenceFile(medicineId, ReferenceFace.FRONT)
        val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return@withContext false
        try {
            val pixels = bitmap.toPixels()
            val pills = CaptureGate.pillRegions(
                LabImage(pixels),
                reference ?: SizeReference.CARD,
            )
                .sortedByDescending { it.area }
                .take(2)
                .sortedBy { it.left }
            if (pills.size < 2) return@withContext false

            // The regions were found on a scaled copy; the cuts come out of the full photograph.
            val factor = bitmap.width / pixels.width.toDouble()
            val cuts = pills.map { cutOut(bitmap, it, factor) }
            listOf(ReferenceFace.FRONT, ReferenceFace.BACK).forEachIndexed { index, face ->
                app.photos.referenceFile(medicineId, face).outputStream().use {
                    cuts[index].compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, it)
                }
            }
            cuts.forEach { if (it != bitmap) it.recycle() }
            true
        } catch (error: Throwable) {
            // A photograph that cannot be cut up is still a photograph of the front.
            false
        } finally {
            bitmap.recycle()
        }
    }

    /** One pill out of the photograph, with enough round it to still read as a pill on a surface. */
    private fun cutOut(bitmap: Bitmap, region: Segmenter.Region, factor: Double): Bitmap {
        val pad = max(region.width, region.height) * factor * CROP_MARGIN
        val left = ((region.left * factor) - pad).toInt().coerceIn(0, bitmap.width - 1)
        val top = ((region.top * factor) - pad).toInt().coerceIn(0, bitmap.height - 1)
        val right = (((region.right + 1) * factor) + pad).toInt().coerceIn(left + 1, bitmap.width)
        val bottom = (((region.bottom + 1) * factor) + pad).toInt().coerceIn(top + 1, bitmap.height)
        return Bitmap.createBitmap(bitmap, left, top, right - left, bottom - top)
    }

    /**
     * Whether the photograph just taken is enough on its own.
     *
     * Everything this needs is already on the phone: the face that was just written, and the
     * faces of the other medicines in the same doses. A photograph that cannot be read at all
     * counts as not enough, because a reference the segmenter cannot find a pill in is not one
     * the check can use either.
     */
    private suspend fun judge(medicineId: Long): FaceCheck.Verdict = withContext(Dispatchers.Default) {
        val mine = descriptorOf(app.photos.referenceFile(medicineId, ReferenceFace.FRONT))
            ?: return@withContext FaceCheck.Verdict.TurnItOver(
                "That photograph was hard to read, so take the other side too.",
            )

        val nearest = sharingADose(medicineId)
            .mapNotNull { other ->
                app.database.medicines().referenceList(other)
                    .mapNotNull { descriptorOf(File(it.path)) }
                    .minOfOrNull { Distance.between(mine.descriptor, it.descriptor) }
            }
            .minOrNull()

        FaceCheck.verdict(marking = mine.marking, nearest = nearest)
    }

    /** The other medicines that turn up in a dose time this one is in. */
    private suspend fun sharingADose(medicineId: Long): List<Long> {
        val items = app.database.schedule().allItemsNow()
        val slots = items.filter { it.medicationId == medicineId }.map { it.slotId }.toSet()
        return items
            .filter { it.slotId in slots && it.medicationId != medicineId }
            .map { it.medicationId }
            .distinct()
    }

    private class Face(val descriptor: Descriptor, val marking: Double)

    private companion object {
        /**
         * How much of the pill's own size is kept round it when the photograph is cut in two.
         *
         * Three quarters each side, so the pill is about a sixth of its own cutting and the
         * surface is still most of it. The segmenter takes the background to be the commonest
         * colour in the frame, so a cutting trimmed tight to the pill would have the pill as its
         * background and nothing in it to find.
         */
        const val CROP_MARGIN = 0.75
        const val JPEG_QUALITY = 90
    }

    private fun descriptorOf(file: File): Face? {
        val bitmap = BitmapFactory.decodeFile(file.absolutePath) ?: return null
        val lab = LabImage(bitmap.toPixels())
        bitmap.recycle()
        val region = CaptureGate.pillRegions(lab).maxByOrNull { it.area } ?: return null
        return Face(
            descriptor = Descriptor.of(lab, region, region.longSide),
            marking = FaceCheck.marking(lab, region),
        )
    }

    fun cancelled(step: Step) {
        app.photos.deleteReference(step.medicineId, step.face)
    }

    /**
     * There is no "its dosage cannot be verified" here any more: out of scope for this version
     * (user, 2026-12-04). A medicine that cannot be photographed usefully is dragged into the
     * no-image group on the dose times screen, which clears `requiresImage` for it.
     */
}

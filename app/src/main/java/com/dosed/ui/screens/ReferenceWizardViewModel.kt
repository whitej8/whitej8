package com.dosed.ui.screens

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dosed.DosedApp
import com.dosed.data.db.entities.MedReferenceEntity
import com.dosed.domain.MedicationForm
import com.dosed.domain.ReferenceFace
import com.dosed.trace
import com.dosed.ui.camera.Measured
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.io.File

/**
 * The walkthrough that asks for the photographs the check matches against.
 *
 * It is walked, one medicine at a time, with a confirmation step and an advance to the next: not
 * a list to keep revisiting. There are no counts anywhere in it, never "1 of 10", because that
 * implies a target out of a number that means nothing (SPEC.md section 9).
 *
 * It is also where a medicine stops being checked. Nothing is sorted into groups by hand: saying
 * "this is not something to photograph" here is what moves an inhaler out of what the camera
 * looks for, and it is one step rather than a setting to find.
 *
 * **Nothing advances by itself any more.** The photograph used to be taken, judged and left
 * behind in the same second, with the next medicine already on screen. What was measured off it
 * is now shown to the person holding the tablet, who is the only one who can see that 22.8 mm is
 * not the size of the thing in their hand, and the walkthrough waits for them (user, 2026-12-08).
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
         * A second photograph asked for with no reason given is the thing that makes a
         * walkthrough feel arbitrary.
         */
        val because: String? = null,
    ) {
        /** The medicine as the person knows it: "folic acid 1 mg". */
        val itemLabel: String get() = "$name $strength".trim()

        val instruction: String
            get() = form.referenceWording(second = second, ruler = "card", item = itemLabel)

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

        /**
         * The photograph is taken and read. What it says is on screen, and the person says
         * whether it is right before anything moves on.
         *
         * [wantsOtherSide] is decided once, here, and both the screen and the advance read it.
         * They used to decide it separately from `measured.sides`, and on the step that is
         * already photographing the second side that number is 1 by definition, because the
         * photograph is cut in two only when there is a second file to cut it into. So the
         * screen asked for the other side again on the very step that was providing it, for
         * ever (user, 2026-12-09). **A second side is wanted only when the first photograph did
         * not already hold both.**
         */
        data class Confirming(
            val step: Step,
            val measured: Measured,
            val wantsOtherSide: Boolean,
        ) : State

        /** Every medicine in a dose has what the check needs. */
        data object Finished : State
    }

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state.asStateFlow()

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

    /** The person has read what it is for and fetched the bottles. */
    fun begin() {
        viewModelScope.launch { advance() }
    }

    /**
     * The medicines still owed a photograph: in a dose, still checked, and missing a face. A
     * medicine that is not something to photograph has already left this queue.
     */
    private suspend fun advance() {
        val medicines = app.database.medicines()

        // **Two pictures of a pill is the whole of what is wanted, so two pictures ends it.**
        // Count them, and nothing asks for another side once there are two, whatever any flag
        // left over from an earlier photograph says (user, 2026-12-09). The flag and the count
        // can disagree: both faces can arrive from one photograph while the flag still says a
        // second side is owed, and that disagreement is what had the walkthrough asking for the
        // reverse of a pill it already had both sides of.
        for (medicine in medicines.needingReferences().first()) {
            if (medicines.referenceList(medicine.id).size >= FACES_WANTED) {
                trace("wizard: ${medicine.id} already has $FACES_WANTED images, not asking again")
                medicines.setNeedsBackFace(medicine.id, false)
            }
        }

        val owed = medicines.needingReferences().first()
        trace("wizard: still owed ${owed.map { it.id }}")
        val next = owed.firstOrNull()
        if (next == null) {
            trace("wizard: finished")
            _state.value = State.Finished
            return
        }
        val faces = medicines.referenceList(next.id).map { it.face }
        // `first` here, with no fallback, was a crash waiting for a medicine photographed in a
        // second shape: `referenceList` returns every shape, the query that says what is owed
        // counts only shape 0, so both faces can be on the list of a medicine that is still
        // owed one. The front is the one to ask for again when that happens.
        val face = ReferenceFace.entries.firstOrNull { it !in faces } ?: ReferenceFace.FRONT
        val second = face == ReferenceFace.BACK
        trace("wizard: asking ${next.id} for $face, second=$second, faces on record=$faces")
        _state.value = State.Asking(
            Step(
                medicineId = next.id,
                name = next.name,
                strength = next.strength,
                form = next.form,
                face = face,
                second = second,
                because = reason.takeIf { second && reasonFor == next.id },
            ),
        )
    }

    fun photoUri(step: Step): Uri = app.photos.referenceUri(step.medicineId, step.face)

    /** Where the in-app camera writes, which is straight into the file the check will read. */
    fun photoFile(step: Step): File = app.photos.referenceFile(step.medicineId, step.face)

    /** Where the second face goes when the photograph turns out to have both boxes filled. */
    fun backFile(step: Step): File =
        app.photos.referenceFile(step.medicineId, ReferenceFace.BACK)

    /**
     * The photograph is read. Record what it gave and show it to the person.
     *
     * Retaking replaces: one face of one shape of one medicine is one row and one file. The row
     * is written now rather than on confirmation, because the file is already on disk under that
     * name and a row that disagrees with the file is worse than a row written a moment early.
     */
    fun took(step: Step, measured: Measured) {
        viewModelScope.launch {
            val bothFaces = step.face == ReferenceFace.FRONT && measured.sides >= 2
            trace(
                "wizard: took ${step.medicineId} ${step.face}, sides=${measured.sides}, " +
                    "width=${measured.widthMm?.let { "%.1f".format(it) } ?: "none"}",
            )
            app.database.medicines().putReference(
                MedReferenceEntity(
                    medicationId = step.medicineId,
                    face = step.face,
                    path = app.photos.referenceFile(step.medicineId, step.face).absolutePath,
                    capturedAtUtcMillis = System.currentTimeMillis(),
                    widthMm = measured.widthMm,
                    lengthMm = measured.lengthMm,
                ),
            )
            if (bothFaces) {
                app.database.medicines().putReference(
                    MedReferenceEntity(
                        medicationId = step.medicineId,
                        face = ReferenceFace.BACK,
                        path = app.photos.referenceFile(
                            step.medicineId,
                            ReferenceFace.BACK,
                        ).absolutePath,
                        capturedAtUtcMillis = System.currentTimeMillis(),
                        widthMm = measured.widthMm,
                        lengthMm = measured.lengthMm,
                    ),
                )
            }
            _state.value = State.Confirming(
                step = step,
                measured = measured,
                // Only the front step can leave a side owing. By the time the back is being
                // photographed, the front is on record and this one is the other side.
                wantsOtherSide = step.face == ReferenceFace.FRONT && measured.sides < 2,
            )
        }
    }

    /**
     * The person says the photograph is of what the screen says it is.
     *
     * One face is not refused and never was the person's fault: they had one tablet to put down,
     * or the second one rolled. The photograph is kept and the other side is asked for next,
     * because a pill at dose time lands whichever way up it falls, and a reference that only has
     * one side cannot match the other one (user, 2026-12-08).
     */
    fun confirmed(confirming: State.Confirming) {
        viewModelScope.launch {
            val step = confirming.step
            val needsOtherSide = confirming.wantsOtherSide
            app.database.medicines().setNeedsBackFace(
                id = step.medicineId,
                needed = needsOtherSide,
            )
            reason = if (needsOtherSide) {
                "Only one of these was in the last photo, so I have the front of it. A pill " +
                    "lands whichever way up it falls, so I need the rear too."
            } else {
                null
            }
            reasonFor = step.medicineId.takeIf { reason != null }
            trace("wizard: confirmed ${step.medicineId}, other side wanted=$needsOtherSide")
            advance()
        }
    }

    /** Something in the report is wrong. Throw the photograph away and open the camera again. */
    fun retake(step: Step) {
        viewModelScope.launch {
            app.photos.deleteReference(step.medicineId, step.face)
            trace("wizard: retaking ${step.medicineId} ${step.face}")
            advance()
        }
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

/**
 * How many pictures of a pill the walkthrough is after: a front and a rear.
 *
 * A pill at dose time lands whichever way up it falls, and a tablet printed on one side has two
 * faces that do not look alike, so one picture covers one of the two ways it can present itself.
 * Two is also the end of it: the count is what stops the asking.
 */
private val FACES_WANTED = ReferenceFace.entries.size

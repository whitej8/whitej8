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
    ) {
        val instruction: String get() = form.referenceWording(second)
    }

    sealed interface State {
        data object Loading : State

        data class Asking(val step: Step) : State

        /** Feedback inside the step, not a screen to dismiss. It advances by itself. */
        data class Took(val step: Step) : State

        /** Every medicine in a dose has what the check needs. */
        data object Finished : State
    }

    private val _state = MutableStateFlow<State>(State.Loading)
    val state: StateFlow<State> = _state.asStateFlow()

    private var queue: List<Long> = emptyList()

    init {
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
        _state.value = State.Asking(
            Step(
                medicineId = next.id,
                name = next.name,
                strength = next.strength,
                form = next.form,
                face = face,
                second = ReferenceFace.FRONT in faces,
            ),
        )
    }

    fun photoUri(step: Step): Uri = app.photos.referenceUri(step.medicineId, step.face)

    /** Retaking replaces: one face of one medicine is one row and one file. */
    fun took(step: Step) {
        viewModelScope.launch {
            app.database.medicines().putReference(
                MedReferenceEntity(
                    medicationId = step.medicineId,
                    face = step.face,
                    path = app.photos.referenceFile(step.medicineId, step.face).absolutePath,
                    capturedAtUtcMillis = System.currentTimeMillis(),
                ),
            )
            _state.value = State.Took(step)
            advance()
        }
    }

    fun cancelled(step: Step) {
        app.photos.deleteReference(step.medicineId, step.face)
    }

    /**
     * Not something to photograph. The medicine stays in the dose and is listed on the dose
     * screen as a line to read; the camera simply stops looking for it, and its absence from a
     * photo can never make a check fail (SPEC.md section 5).
     */
    fun notPhotographable(step: Step) {
        viewModelScope.launch {
            app.database.medicines().setRequiresImage(step.medicineId, false)
            app.photos.deleteReferences(step.medicineId)
            advance()
        }
    }
}

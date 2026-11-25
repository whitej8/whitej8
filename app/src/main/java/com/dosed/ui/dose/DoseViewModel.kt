package com.dosed.ui.dose

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dosed.DosedApp
import com.dosed.domain.DoseStatus
import com.dosed.domain.DoseTimeFormat
import com.dosed.domain.ExpectedDose
import com.dosed.domain.ExpectedLine
import com.dosed.vision.Descriptor
import com.dosed.vision.DoseCheck
import com.dosed.vision.LabImage
import com.dosed.vision.Pixels
import com.dosed.vision.Segmenter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant

/**
 * One dose, from the camera opening to the dose closing.
 *
 * **A dose can always be cleared by the person taking it.** No state of this screen, no camera
 * failure and no revoked permission may leave a dose uncloseable (SPEC.md section 2).
 */
class DoseViewModel(private val app: DosedApp, private val eventId: Long) : ViewModel() {

    data class State(
        val doseName: String = "",
        val expectation: ExpectedDose? = null,
        /** Nothing to capture: it clears with a plain Taken and sends nothing. */
        val nothingToPhotograph: Boolean = false,
        val checking: Boolean = false,
        /** What the check said, shown over the live preview with the one change that would fix it. */
        val problem: String? = null,
        val fix: String? = null,
        /** The same failure this many times running: stop coaching, offer the way out. */
        val sameFailureCount: Int = 0,
        val escalated: Boolean = false,
        val caregiverName: String? = null,
        val caregiverNumber: String? = null,
        /** The camera could not start at all, so the dose closes without a capture. */
        val cameraUnavailable: String? = null,
        /** Said out loud rather than fallen back on silently. */
        val usingFallbackMatcher: Boolean = false,
        val analysisOnly: Boolean = false,
        val closed: DoseStatus? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var lastCapture: Bitmap? = null

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val event = app.database.doseLog().event(eventId) ?: return
        val slot = app.database.schedule().slot(event.slotId)
        val expectation = app.doses.expectationFor(
            event.slotId,
            Instant.ofEpochMilli(event.scheduledUtcMillis),
        )
        val caregiver = app.database.caregivers().list().firstOrNull()
        val threshold = app.settings.current().repeatedFailureThreshold
        val state = app.database.doseLog().alarmState(eventId)

        _state.value = _state.value.copy(
            doseName = slot?.let { DoseTimeFormat.label(it.minuteOfDay) } ?: "",
            expectation = expectation,
            nothingToPhotograph = expectation.nothingToPhotograph,
            sameFailureCount = state?.sameFailureCount ?: 0,
            escalated = (state?.sameFailureCount ?: 0) >= threshold,
            caregiverName = caregiver?.name,
            caregiverNumber = caregiver?.mobileNumber,
            closed = event.status.takeIf { it != DoseStatus.OPEN },
        )
    }

    /** CameraX refused to bind the three together, so analysis is doing the capturing. */
    fun analysingPreviewDirectly() {
        _state.value = _state.value.copy(analysisOnly = true)
    }

    fun cameraFailed(reason: String) {
        _state.value = _state.value.copy(cameraUnavailable = reason)
    }

    fun captured(bitmap: Bitmap) {
        lastCapture?.takeIf { it != bitmap }?.recycle()
        lastCapture = bitmap
        _state.value = _state.value.copy(checking = true)

        viewModelScope.launch {
            val outcome = withContext(Dispatchers.Default) { check(bitmap) }
            when (val verdict = outcome.verdict) {
                DoseCheck.Verdict.YouDosed -> close(DoseStatus.TAKEN, null, null)

                is DoseCheck.Verdict.NotRight -> {
                    val same = _state.value.problem == verdict.problem
                    val count = if (same) _state.value.sameFailureCount + 1 else 1
                    val threshold = app.settings.current().repeatedFailureThreshold
                    app.database.doseLog().alarmState(eventId)?.let { state ->
                        app.database.doseLog().putAlarmState(
                            state.copy(
                                retakes = state.retakes + 1,
                                lastFailure = verdict.problem,
                                sameFailureCount = count,
                            ),
                        )
                    }
                    _state.value = _state.value.copy(
                        checking = false,
                        problem = verdict.problem,
                        fix = verdict.fix,
                        sameFailureCount = count,
                        // After the same failure this many times, stop coaching and change what
                        // the screen offers. Repeating advice that has not worked is how someone
                        // gives up on the app.
                        escalated = count >= threshold,
                        usingFallbackMatcher = !outcome.usedEmbedder,
                    )
                }
            }
        }
    }

    private suspend fun check(bitmap: Bitmap): DoseCheck.Outcome {
        val expectation = _state.value.expectation
            ?: return DoseCheck.Outcome(
                DoseCheck.Verdict.NotRight("This dose has nothing in it.", ""),
                usedEmbedder = false,
                regionsFound = 0,
            )

        val pixels = bitmap.toPixels()
        return DoseCheck.run(
            pixels = pixels,
            expected = expectation.checked,
            enrolled = enrolledSet(),
            doseName = _state.value.doseName,
            // The embedder is not on the phone yet, so the coarse fallback answers and the screen
            // says so. A build tested without the model is a test of the fallback.
            embedderAvailable = false,
        )
    }

    /** The whole enrolled set, so a medicine from another dose can be named. */
    private suspend fun enrolledSet(): List<DoseCheck.Enrolled> {
        val medicines = app.database.medicines().activeList().filter { it.requiresImage }
        val lookalikes = app.database.medicines().lookalikePairsNow()
        return medicines.mapNotNull { medicine ->
            val faces = app.database.medicines().referenceList(medicine.id).mapNotNull { reference ->
                val bitmap = android.graphics.BitmapFactory.decodeFile(reference.path)
                    ?: return@mapNotNull null
                val pixels = bitmap.scaledToCheckSize().toPixels()
                val lab = LabImage(pixels)
                val region = Segmenter.regions(lab).maxByOrNull { it.area }
                region?.let { Descriptor.of(lab, it, it.longSide) }
            }
            if (faces.isEmpty()) {
                null
            } else {
                DoseCheck.Enrolled(
                    medicineId = medicine.id,
                    name = medicine.name,
                    faces = faces,
                    lookalikeIds = lookalikes
                        .filter { it.medicationIdA == medicine.id || it.medicationIdB == medicine.id }
                        .map { if (it.medicationIdA == medicine.id) it.medicationIdB else it.medicationIdA }
                        .toSet(),
                )
            }
        }
    }

    /** A dose whose contents are all in the no-image group: a plain Taken, and nothing is sent. */
    fun takePlain() {
        viewModelScope.launch { close(DoseStatus.TAKEN, null, null) }
    }

    /**
     * Taken anyway, in the person's own words: "I checked, these are right".
     *
     * The photo and what the check said go to the caregiver. Nothing is blocked and nothing is
     * hidden, which is the whole of why the override and the message are one feature.
     */
    fun clearByHand() {
        viewModelScope.launch {
            val verdict = _state.value.problem
            val photo = lastCapture?.let { app.photos.writeOverridePhoto(eventId, it) }
            close(DoseStatus.CLEARED_BY_HAND, verdict, photo?.absolutePath)

            val event = app.database.doseLog().event(eventId) ?: return@launch
            if (_state.value.cameraUnavailable != null) {
                app.caregiver.clearedWithNoCamera(event)
            } else {
                app.caregiver.clearedByHand(event, verdict, photo?.absolutePath)
            }
        }
    }

    private suspend fun close(status: DoseStatus, verdict: String?, photoPath: String?) {
        val log = app.database.doseLog()
        log.close(
            id = eventId,
            status = status,
            closedUtcMillis = System.currentTimeMillis(),
            clearedByHand = status == DoseStatus.CLEARED_BY_HAND,
            checkVerdict = verdict,
            photoPath = photoPath,
        )
        log.deleteAlarmState(eventId)
        app.notifications.cancelDose(eventId)
        // Pill counts come down at the dose, on Taken and on Cleared by hand, never on Missed:
        // that is when a pill is actually consumed (SPEC.md section 12).
        app.stock.consumeForDose(eventId)
        app.coordinator.tick()
        _state.value = _state.value.copy(closed = status, checking = false)
    }

    override fun onCleared() {
        lastCapture?.recycle()
        lastCapture = null
        super.onCleared()
    }
}

/** The check runs on a modest image: a phone frame is far more pixels than the rules need. */
fun Bitmap.scaledToCheckSize(target: Int = 480): Bitmap {
    if (width <= target) return this
    val scaled = height.toDouble() / width
    return Bitmap.createScaledBitmap(this, target, (target * scaled).toInt().coerceAtLeast(1), true)
}

fun Bitmap.toPixels(): Pixels {
    val scaled = scaledToCheckSize()
    val argb = IntArray(scaled.width * scaled.height)
    scaled.getPixels(argb, 0, scaled.width, 0, 0, scaled.width, scaled.height)
    return Pixels(scaled.width, scaled.height, argb)
}

/** Only ever called from the override. A dose that passes writes nothing. */
fun com.dosed.data.PhotoStore.writeOverridePhoto(eventId: Long, bitmap: Bitmap): File? =
    runCatching {
        val file = overrideFile(eventId)
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 85, it) }
        file
    }.getOrNull()

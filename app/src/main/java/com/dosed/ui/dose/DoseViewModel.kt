package com.dosed.ui.dose

import android.graphics.Bitmap
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.dosed.DosedApp
import com.dosed.trace
import com.dosed.ui.camera.decodeDownsampled
import com.dosed.domain.CaregiverMessages
import com.dosed.domain.CourseFinished
import com.dosed.domain.DoseSchedule
import com.dosed.domain.DoseStatus
import com.dosed.domain.DoseTimeFormat
import com.dosed.domain.ExpectedDose
import com.dosed.domain.ExpectedLine
import com.dosed.vision.CaptureGate
import com.dosed.vision.Descriptor
import com.dosed.vision.DoseCheck
import com.dosed.vision.LabImage
import com.dosed.vision.Pixels
import com.dosed.vision.Segmenter
import com.dosed.vision.SizeCheck
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * What the camera says before it has anything else to say.
 *
 * It was "Hold still", from when the camera fired by itself and stillness was the last thing it
 * waited for. Nothing waits for stillness now: the photograph is taken when the person presses
 * the shutter (user, 2026-12-07), so the opening line says that instead of asking for something
 * that no longer matters.
 */
internal const val TAKE_THE_PHOTO = "Hold the dose in frame and take the photo"

/** What it says between the press and the check, because measuring is not instant. */
internal const val WORKING_ON_IT = "Got it. Working on it."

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
        /**
         * What the camera says while it waits: what is missing from the frame, or that it looks
         * right and the shutter is there to press.
         *
         * It was the fixed words "Hold still", which was the only thing the camera ever knew to
         * ask for, because stillness was the only thing it waited for (user, 2026-12-04).
         */
        val hint: String = TAKE_THE_PHOTO,
        /** What the check said, shown over the live preview with the one change that would fix it. */
        val problem: String? = null,
        val fix: String? = null,
        /** Which kind of failure it is, in the check's own words. */
        val headline: String = DoseCheck.DOSAGE_ERROR,
        /** The same failure this many times running: stop coaching, offer the way out. */
        val sameFailureCount: Int = 0,
        val escalated: Boolean = false,
        val caregiverName: String? = null,
        val caregiverNumber: String? = null,
        /** The camera could not start at all, so the dose closes without a capture. */
        val cameraUnavailable: String? = null,
        /**
         * The camera was open and the photograph itself failed: the lens was taken by another
         * app, the write failed, the frame never arrived. Told apart from a failed check on
         * purpose, because a failed check is about the pills and has a correction to try, and
         * this is about the phone, where the only useful offers are another go and the way out.
         */
        val captureProblem: String? = null,
        /** Said out loud rather than fallen back on silently. */
        val usingFallbackMatcher: Boolean = false,
        /**
         * How long the delay puts a dose off for, and whether a hold for home is on offer.
         *
         * Both are on this screen as well as on the notification, because once the camera is
         * open the notification is gone and backing out was the only way to put a dose off
         * (user, 2026-12-04).
         */
        val delayMinutes: Int = 0,
        val awayFromHome: Boolean = false,
        /**
         * False when the check could not establish a scale, so the sizes went unchecked.
         *
         * Said out loud. A pass that did not check size is not the same as one that did, and
         * size is the only thing separating two strengths of the same tablet.
         */
        val sizeChecked: Boolean = true,
        /** Put off, by a timer or until home: the screen's job here is finished. */
        val putOff: Boolean = false,
        val analysisOnly: Boolean = false,
        val closed: DoseStatus? = null,
        /**
         * Said on screen once the caregiver has been asked, because the tap did the sending.
         *
         * It used to be an intent: the phone's messaging app opened with the number, the words
         * and the picture filled in, and the person tapped send. Somebody confused enough to ask
         * for help should not have to work a share sheet (user, 2026-12-05), so the message goes
         * through the outbox like every other alert and this line says so.
         */
        val helpSent: String? = null,
        /**
         * Courses this dose just finished, said on the success screen and nowhere else.
         *
         * Empty for every ordinary dose, which is almost all of them: most medicines do not end.
         */
        val coursesFinished: List<CourseFinished> = emptyList(),
    ) {
        /** A dosage error is about the pills. Everything else is about the phone or the setup. */
        val isDosageError: Boolean get() = headline == DoseCheck.DOSAGE_ERROR
    }

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    private var lastCapture: Bitmap? = null

    /**
     * The day and the dose time this event belongs to, kept from the load.
     *
     * The dose's own day, not today: a dose opened just after midnight still belongs to the day
     * it was due, and a course counts days of the course rather than days of the clock.
     */
    private var doseDate: LocalDate? = null
    private var doseMinuteOfDay: Int? = null

    /** The enrolled set, built on the first capture of this screen and kept for the rest. */
    private var enrolled: List<DoseCheck.Enrolled>? = null

    init {
        viewModelScope.launch {
            hush()
            load()
        }
    }

    /**
     * The alarm stops the moment the camera is open (user, 2026-12-09).
     *
     * Somebody standing over their pills with the phone in their hand has answered the alarm, and
     * leaving it ringing while they work is the app shouting at someone already doing what it
     * asked. The screen says as much about the delay controls, that once the camera is open the
     * notification is gone, and it was not true: nothing cancelled it, so it rang on through the
     * capture and the check.
     *
     * It is silenced rather than settled. The dose is still open and nothing has been taken, so
     * the next alarm is pushed out by one repeat instead of being cancelled: walk away from this
     * screen without finishing and it comes back, which is the whole point of it.
     */
    private suspend fun hush() {
        app.notifications.cancelDose(eventId)
        val state = app.database.doseLog().alarmState(eventId) ?: return
        val quietUntil = Instant.now()
            .plusSeconds(DoseSchedule.MINIMUM_REPEAT_MINUTES * 60L)
            .toEpochMilli()
        // Never bring an alarm forward: a delay the person asked for outranks this.
        if ((state.nextAlarmUtcMillis ?: 0L) >= quietUntil) return
        app.database.doseLog().putAlarmState(state.copy(nextAlarmUtcMillis = quietUntil))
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

        doseDate = Instant.ofEpochMilli(event.scheduledUtcMillis)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
        doseMinuteOfDay = slot?.minuteOfDay

        _state.value = _state.value.copy(
            doseName = slot?.let { DoseTimeFormat.heading(it.minuteOfDay) } ?: "",
            expectation = expectation,
            nothingToPhotograph = expectation.nothingToPhotograph,
            sameFailureCount = state?.sameFailureCount ?: 0,
            escalated = (state?.sameFailureCount ?: 0) >= threshold,
            caregiverName = caregiver?.name,
            caregiverNumber = caregiver?.mobileNumber,
            delayMinutes = app.settings.current().alertDelayMinutes
                .coerceAtLeast(DoseSchedule.MINIMUM_REPEAT_MINUTES),
            awayFromHome = app.home.isAwayFromHome(),
            closed = event.status.takeIf { it != DoseStatus.OPEN },
        )
    }

    /** What the camera is waiting for, from the analysis thread. */
    fun hint(text: String) {
        if (_state.value.hint != text) {
            _state.value = _state.value.copy(hint = text)
        }
    }

    /** CameraX refused to bind the three together, so analysis is doing the capturing. */
    fun analysingPreviewDirectly() {
        _state.value = _state.value.copy(analysisOnly = true)
    }

    fun cameraFailed(reason: String) {
        _state.value = _state.value.copy(cameraUnavailable = reason)
    }

    /** The photograph failed with the camera already open. */
    fun captureFailed(reason: String) {
        _state.value = _state.value.copy(captureProblem = reason, checking = false)
    }

    /** Asked once per dose, so Call and then Text is one message rather than two. */
    private var helpAsked = false

    /**
     * Ask the caregiver, with the photograph of what is actually in the hand.
     *
     * **The tap is the whole of it.** Whether they chose to call or to text, the message and the
     * picture go, with nothing further to confirm (user, 2026-12-05): somebody who has failed a
     * dose check three times and reached for help is the last person who should be handed a
     * share sheet. Call sends it too, so the caregiver is looking at the pills when they answer.
     *
     * It goes through the outbox, which retries and says so on Today if it cannot get through
     * (SPEC.md section 6), so nobody is left believing a message went when it did not.
     */
    fun askForHelp() {
        if (helpAsked) return
        helpAsked = true
        val bitmap = lastCapture
        val problem = _state.value.problem
        val who = _state.value.caregiverName ?: _state.value.caregiverNumber
        viewModelScope.launch {
            val photo = bitmap?.let {
                withContext(Dispatchers.IO) {
                    runCatching {
                        app.photos.helpFile(eventId).also { target ->
                            target.outputStream().use { out ->
                                it.compress(Bitmap.CompressFormat.JPEG, 85, out)
                            }
                        }
                    }.getOrNull()
                }
            }
            app.caregiver.requestedAssistance(
                doseTime = doseMinuteOfDay
                    ?.let { DoseTimeFormat.label(it) }
                    ?: _state.value.doseName,
                problem = problem,
                photoPath = photo?.absolutePath,
            )
            _state.value = _state.value.copy(
                helpSent = who?.let { "Asked $it, with the photo." } ?: "Asked your caregiver.",
            )
        }
    }

    /** Another go: the camera is still bound, so this only clears the message. */
    fun tryCaptureAgain() {
        _state.value = _state.value.copy(captureProblem = null)
    }

    fun captured(bitmap: Bitmap) {
        lastCapture?.takeIf { it != bitmap }?.recycle()
        lastCapture = bitmap
        _state.value = _state.value.copy(checking = true)

        viewModelScope.launch {
            // The reference camera says every step out loud and the dose camera said nothing at
            // all, so a dose that took minutes left no trace of where they went (user,
            // 2026-12-09). One filter, `adb logcat -s Dosed`, now catches both.
            val began = System.currentTimeMillis()
            trace("dose check: start ${bitmap.width}x${bitmap.height}")
            val outcome = withContext(Dispatchers.Default) { check(bitmap) }
            trace(
                "dose check: ${outcome.verdict.javaClass.simpleName}, " +
                    "${outcome.regionsFound} regions, sizeChecked=${outcome.sizeChecked}, " +
                    "${System.currentTimeMillis() - began} ms",
            )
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
                        headline = verdict.headline,
                        sameFailureCount = count,
                        // After the same failure this many times, stop coaching and change what
                        // the screen offers. Repeating advice that has not worked is how someone
                        // gives up on the app.
                        escalated = count >= threshold,
                        usingFallbackMatcher = !outcome.usedEmbedder,
                        sizeChecked = outcome.sizeChecked,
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
        // Built once and kept. References cannot change while this screen is open: the only way
        // to add or replace one is the walkthrough, which this screen is not. Rebuilding it per
        // capture meant every retake paid for every reference again.
        enrolled?.let { return it }
        val built = buildEnrolled()
        enrolled = built
        trace("dose check: enrolled ${built.size} medicines, ${built.sumOf { it.faces.size }} faces")
        return built
    }

    private suspend fun buildEnrolled(): List<DoseCheck.Enrolled> {
        val medicines = app.database.medicines().activeList().filter { it.requiresImage }
        val lookalikes = app.database.medicines().lookalikePairsNow()
        return medicines.mapNotNull { medicine ->
            // Every shape and every face of it. A supplement sold as a mixture of tablets and
            // softgels in one tub is one medicine with two shapes, and a pill that fails because
            // it is the other shape in the same bottle is a false failure every single day
            // (user, 2026-12-04).
            val references = app.database.medicines().referenceList(medicine.id)
            val faces = references.mapNotNull { reference ->
                // Downsampled while it is read, never after. A reference taken before the camera
                // cropped them is the whole 4096x3072 frame, which `decodeFile` turns into 50 MB
                // of bitmap to then throw nearly all of away; ten of those on every shutter press
                // is why a dose took minutes to answer (user, 2026-12-09). The check works at 480
                // pixels across, so nothing above is of any use to it.
                val bitmap = decodeDownsampled(File(reference.path), REFERENCE_READ_WIDTH)
                    ?: return@mapNotNull null
                val pixels = bitmap.toPixels()
                bitmap.recycle()
                val lab = LabImage(pixels)
                // Not the card: it is pale, solid, and in a reference photograph it is
                // usually the largest thing in the frame.
                val region = CaptureGate.pillRegions(lab).maxByOrNull { it.area }
                region?.let { Descriptor.of(lab, it, it.longSide) }
            }
            if (faces.isEmpty()) {
                null
            } else {
                DoseCheck.Enrolled(
                    medicineId = medicine.id,
                    name = medicine.name,
                    faces = faces,
                    // The size of shape 0, measured against a card when that photograph was
                    // taken. A medicine with several shapes of different sizes has no one size,
                    // so it gets none and is not size checked.
                    size = sizeOf(references),
                    lookalikeIds = lookalikes
                        .filter { it.medicationIdA == medicine.id || it.medicationIdB == medicine.id }
                        .map { if (it.medicationIdA == medicine.id) it.medicationIdB else it.medicationIdA }
                        .toSet(),
                )
            }
        }
    }

    /**
     * What this medicine really measures, if its references agree on one answer.
     *
     * Shape 0 only, and only when every measured reference of shape 0 says the same thing within
     * the tolerance. A medicine photographed in two shapes of different sizes genuinely has no
     * single size, and inventing one from the first reference would fail the other shape every
     * time it came up.
     */
    private fun sizeOf(
        references: List<com.dosed.data.db.entities.MedReferenceEntity>,
    ): SizeCheck.Known? {
        val measured = references
            .filter { it.shape == 0 }
            .mapNotNull { reference ->
                val length = reference.lengthMm ?: return@mapNotNull null
                val width = reference.widthMm ?: return@mapNotNull null
                SizeCheck.Known(lengthMm = length, widthMm = width)
            }
        if (measured.isEmpty()) return null
        val longest = measured.maxOf { it.lengthMm }
        val shortest = measured.minOf { it.lengthMm }
        if (longest - shortest > SizeCheck.toleranceFor(shortest)) return null
        return SizeCheck.Known(
            lengthMm = measured.sumOf { it.lengthMm } / measured.size,
            widthMm = measured.sumOf { it.widthMm } / measured.size,
        )
    }

    /**
     * Put it off for one delay, exactly as the notification's own action does.
     *
     * The cutoff is not moved by delaying, which is what keeps a repeatable delay from being a
     * way of never taking a dose at all.
     */
    fun delay() {
        viewModelScope.launch {
            val log = app.database.doseLog()
            val state = log.alarmState(eventId) ?: return@launch
            val minutes = app.settings.current().alertDelayMinutes
                .coerceAtLeast(DoseSchedule.MINIMUM_REPEAT_MINUTES)
            val until = System.currentTimeMillis() + minutes * 60_000L
            log.putAlarmState(
                state.copy(
                    delays = state.delays + 1,
                    nextAlarmUtcMillis = minOf(until, state.missedCutoffUtcMillis),
                ),
            )
            app.notifications.cancelDose(eventId)
            app.coordinator.tick()
            _state.value = _state.value.copy(putOff = true)
        }
    }

    /**
     * Put it off until the phone is home again: the same delay with a condition instead of a
     * timer. It is held, not silenced, and the cutoff still closes it.
     */
    fun holdForHome() {
        viewModelScope.launch {
            val log = app.database.doseLog()
            val state = log.alarmState(eventId) ?: return@launch
            val hours = app.settings.current().heldRealarmHours
            log.putAlarmState(
                state.copy(
                    waitingForHome = true,
                    nextAlarmUtcMillis = minOf(
                        System.currentTimeMillis() + hours * 3_600_000L,
                        state.missedCutoffUtcMillis,
                    ),
                ),
            )
            app.notifications.cancelDose(eventId)
            app.home.startWatchingIfWaiting()
            app.coordinator.tick()
            _state.value = _state.value.copy(putOff = true)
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
        // Pill counts come down at the dose, on Taken and on a manual review, never on Missed:
        // that is when a pill is actually consumed (SPEC.md section 12).
        app.stock.consumeForDose(eventId)

        // A dose that was taken is day one of any course it starts, and possibly the last day of
        // one. Both on Taken and on a manual review: the pills went in either way.
        val finished = app.medicines.doseTaken(
            medicineIds = _state.value.expectation?.lines?.map { it.medicineId } ?: emptyList(),
            on = doseDate ?: LocalDate.now(),
            slotMinuteOfDay = doseMinuteOfDay ?: 0,
        )

        app.coordinator.tick()
        _state.value = _state.value.copy(
            closed = status,
            checking = false,
            coursesFinished = finished,
        )
    }

    override fun onCleared() {
        lastCapture?.recycle()
        lastCapture = null
        super.onCleared()
    }
}

/**
 * How wide a reference is read at.
 *
 * One step above the 480 the check works at, so the downsample is doing the work rather than the
 * scaler, and a 4096-wide frame costs about 3 MB instead of 50.
 */
private const val REFERENCE_READ_WIDTH = 960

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

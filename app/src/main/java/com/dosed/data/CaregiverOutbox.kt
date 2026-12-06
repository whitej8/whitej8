package com.dosed.data

import android.Manifest
import android.content.pm.PackageManager
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import com.dosed.DosedApp
import com.dosed.data.db.entities.DoseEventEntity
import com.dosed.data.db.entities.OutboundMessageEntity
import com.dosed.domain.CaregiverMessageKind
import com.dosed.domain.CaregiverMessages
import com.dosed.data.messaging.MmsSender
import java.io.File
import com.dosed.domain.DoseTimeFormat
import com.dosed.domain.OutboundState
import com.dosed.domain.WeekInReview
import kotlinx.coroutines.flow.Flow

/**
 * What the caregiver is told, and the outbox that makes sure they are told.
 *
 * **An alert that silently failed to send is the worst failure this app can have**, because
 * silence is indistinguishable from a dose taken on time. So nothing is fired and forgotten:
 * every message is a row that retries with exponential backoff, and one that cannot be sent at
 * all is said out loud on Today (SPEC.md section 6).
 */
class CaregiverOutbox(private val app: DosedApp) {

    fun failedCount(): Flow<Int> = app.database.outbox().failedCount()

    fun all(): Flow<List<OutboundMessageEntity>> = app.database.outbox().all()

    suspend fun doseMissed(event: DoseEventEntity) {
        val time = doseTimeLabel(event)
        val week = weekBehind(event.scheduledUtcMillis)
        queue(CaregiverMessageKind.DOSE_MISSED) { name ->
            CaregiverMessages.doseMissed(name, time, week)
        }
    }

    /**
     * The seven days up to and including the dose being reported.
     *
     * This dose is in it: it is closed as missed before the text is built, so leaving it out
     * would have the tally disagree with the sentence in front of it.
     */
    private suspend fun weekBehind(scheduledUtcMillis: Long): WeekInReview.Tally =
        WeekInReview.of(
            app.database.doseLog()
                .closedSince(scheduledUtcMillis - WeekInReview.MILLIS)
                .filter { it.scheduledUtcMillis <= scheduledUtcMillis }
                .map { it.status },
        )

    suspend fun clearedByHand(event: DoseEventEntity, verdict: String?, photoPath: String?) {
        val time = doseTimeLabel(event)
        queue(CaregiverMessageKind.CLEARED_WITHOUT_PASSING_CHECK, photoPath) { name ->
            CaregiverMessages.clearedWithoutPassingCheck(name, time, verdict)
        }
    }

    suspend fun clearedWithNoCamera(event: DoseEventEntity) {
        val time = doseTimeLabel(event)
        queue(CaregiverMessageKind.CLEARED_NO_PHOTO_CAMERA_UNAVAILABLE) { name ->
            CaregiverMessages.clearedWithNoPhoto(name, time)
        }
    }

    suspend fun stillAway(event: DoseEventEntity, hours: Int) {
        val time = doseTimeLabel(event)
        queue(CaregiverMessageKind.STILL_AWAY) { name ->
            CaregiverMessages.stillAway(name, time, hours)
        }
    }

    /**
     * The person asked for help, so it goes the way every other alert goes.
     *
     * It used to hand the words and the picture to the phone's own messaging app for the person
     * to send themselves, so they could see what was leaving. Somebody confused enough to ask
     * for help should not then have to work a share sheet (user, 2026-12-05): the tap is the
     * consent, and the outbox is what makes sure the message arrives.
     */
    suspend fun requestedAssistance(doseTime: String, problem: String?, photoPath: String?) {
        queue(CaregiverMessageKind.REQUESTED_ASSISTANCE, photoPath) { name ->
            CaregiverMessages.requestedAssistance(name, doseTime, problem)
        }
    }

    suspend fun needsReordering(medicine: String, leftInBottle: Int) {
        queue(CaregiverMessageKind.NEEDS_REORDERING) { name ->
            CaregiverMessages.needsReordering(name, medicine, leftInBottle)
        }
    }

    private suspend fun queue(
        kind: CaregiverMessageKind,
        imagePath: String? = null,
        body: (String) -> String,
    ) {
        val name = app.settings.current().nameOnMessages
        val caregivers = app.database.caregivers().list().filter {
            when (kind) {
                CaregiverMessageKind.NEEDS_REORDERING -> it.reorderWarnings
                else -> it.doseProblems
            }
        }
        for (caregiver in caregivers) {
            app.database.outbox().insert(
                OutboundMessageEntity(
                    caregiverId = caregiver.id,
                    kind = kind,
                    body = body(name),
                    imagePath = imagePath,
                    createdUtcMillis = System.currentTimeMillis(),
                ),
            )
        }
        send()
    }

    /**
     * Sends whatever is due. Called when a message is queued and again from the worker, so a send
     * that failed while the phone had no signal is retried rather than lost.
     */
    suspend fun send(now: Long = System.currentTimeMillis()) {
        val outbox = app.database.outbox()
        val due = outbox.due(now)
        if (due.isEmpty()) return

        val granted = ContextCompat.checkSelfPermission(app, Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED
        val byId = app.database.caregivers().list().associateBy { it.id }

        for (message in due) {
            val number = byId[message.caregiverId]?.mobileNumber
            if (!granted || number.isNullOrBlank()) {
                fail(message, if (granted) "No number for that caregiver" else "No permission to send texts")
                continue
            }
            // A message with a photograph goes as a picture message, with nothing to tap: on a
            // manual review the photograph is the point, because the check did not agree and
            // somebody else may want to look (user, 2026-12-02).
            val photo = message.imagePath
                ?.let(::File)
                ?.takeIf { it.exists() && it.length() > 0 }

            val asPicture = photo?.let {
                MmsSender(app).send(message.id, number, message.body, it)
            }

            if (asPicture?.isSuccess == true) {
                outbox.mark(
                    id = message.id,
                    state = OutboundState.SENT,
                    attempts = message.attempts + 1,
                    nextAttemptUtcMillis = null,
                    sentUtcMillis = now,
                    lastError = null,
                )
                continue
            }

            val result = runCatching {
                val manager = app.getSystemService(SmsManager::class.java)
                    ?: throw IllegalStateException("No SMS service on this phone")
                for (part in manager.divideMessage(message.body)) {
                    manager.sendTextMessage(number, null, part, null, null)
                }
            }
            if (result.isSuccess) {
                outbox.mark(
                    id = message.id,
                    state = OutboundState.SENT,
                    attempts = message.attempts + 1,
                    nextAttemptUtcMillis = null,
                    sentUtcMillis = now,
                    // The words are the alert and they have gone. A picture that could not be
                    // built or handed over is recorded here rather than alarmed about: losing
                    // the words would be the failure, losing the attachment is a note.
                    lastError = asPicture?.exceptionOrNull()?.let {
                        "Sent as text; the photo would not send (${it.message})"
                    },
                )
            } else {
                fail(message, result.exceptionOrNull()?.message ?: "The text would not send")
            }
        }
    }

    /**
     * Exponential backoff, and then it gives up loudly rather than quietly. Today shows what
     * could not be sent, because the one thing that must not happen is nobody knowing.
     */
    private suspend fun fail(message: OutboundMessageEntity, reason: String) {
        val attempts = message.attempts + 1
        val giveUp = attempts >= MAX_ATTEMPTS
        app.database.outbox().mark(
            id = message.id,
            state = if (giveUp) OutboundState.FAILED else OutboundState.PENDING,
            attempts = attempts,
            nextAttemptUtcMillis = if (giveUp) {
                null
            } else {
                System.currentTimeMillis() + BACKOFF_SECONDS[attempts - 1] * 1000L
            },
            sentUtcMillis = null,
            lastError = reason,
        )
    }

    private suspend fun doseTimeLabel(event: DoseEventEntity): String =
        app.database.schedule().slot(event.slotId)
            ?.let { DoseTimeFormat.label(it.minuteOfDay) }
            ?: "The"

    private companion object {
        const val MAX_ATTEMPTS = 6
        val BACKOFF_SECONDS = longArrayOf(30, 120, 600, 1800, 7200, 21600)
    }
}

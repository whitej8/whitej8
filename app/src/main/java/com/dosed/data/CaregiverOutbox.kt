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
import com.dosed.domain.DoseTimeFormat
import com.dosed.domain.OutboundState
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
        queue(CaregiverMessageKind.DOSE_MISSED) { name ->
            CaregiverMessages.doseMissed(name, time)
        }
    }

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
                    lastError = message.imagePath?.let { "Sent as text; the photo did not go with it" },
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

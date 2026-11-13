package com.pillcheck.sms

import com.pillcheck.data.local.OutboundTextEntity
import com.pillcheck.data.local.SmsDao
import com.pillcheck.data.repo.toDomain
import com.pillcheck.data.repo.toEntity
import com.pillcheck.domain.OutboundText
import com.pillcheck.domain.SmsRecipient
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.util.UUID

/**
 * The SMS list and the outbox.
 *
 * Every alert is queued per recipient before anything is sent, so a failed send is retried by
 * [com.pillcheck.work.SmsWorker] rather than lost -- a late alert that silently failed would be
 * the worst failure this app has.
 */
class SmsRepository(private val dao: SmsDao) {

    fun observeRecipients(): Flow<List<SmsRecipient>> =
        dao.observeRecipients().map { rows -> rows.map { it.toDomain() } }

    suspend fun recipients(): List<SmsRecipient> = dao.recipients().map { it.toDomain() }

    suspend fun save(recipient: SmsRecipient) = dao.upsertRecipient(recipient.toEntity())

    suspend fun add(number: String, label: String): SmsRecipient {
        val recipient = SmsRecipient(
            id = UUID.randomUUID().toString(),
            number = number.trim(),
            label = label.trim(),
        )
        dao.upsertRecipient(recipient.toEntity())
        return recipient
    }

    suspend fun delete(id: String) = dao.deleteRecipient(id)

    fun observeOutbox(limit: Int = 50): Flow<List<OutboundText>> =
        dao.observeRecent(limit).map { rows -> rows.map { it.toDomain() } }

    /**
     * Queue one alert for everyone who wants that type. Returns the number of texts queued,
     * which is zero when nobody is on the list -- the app still works, it just tells no one.
     */
    suspend fun queue(alert: AlertComposer.Alert, now: Instant = Instant.now()): Int {
        val targets = recipients().filter { it.wants(alert.type) }
        targets.forEach { recipient ->
            dao.upsertOutbound(
                OutboundTextEntity(
                    id = UUID.randomUUID().toString(),
                    number = recipient.number,
                    body = alert.body,
                    alert = alert.type.name,
                    queuedAt = now.toEpochMilli(),
                    attempts = 0,
                    sentAt = null,
                    lastError = null,
                ),
            )
        }
        return targets.size
    }

    suspend fun pending(): List<OutboundTextEntity> = dao.pending()

    suspend fun markSent(id: String, at: Instant = Instant.now()) =
        dao.markSent(id, at.toEpochMilli())

    suspend fun markAttempt(id: String, error: String?) = dao.markAttempt(id, error)

    suspend fun purgeSent(before: Instant) = dao.purgeSent(before.toEpochMilli())

    companion object {
        /** Give up after this many tries so the outbox cannot grow without bound. */
        const val MAX_ATTEMPTS = 8
    }
}

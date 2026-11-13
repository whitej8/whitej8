package com.pillcheck.sms

import android.content.Context
import com.pillcheck.work.SmsWorker
import java.time.Instant

/**
 * One place that queues an alert and kicks the sender. Everything that raises an alert goes
 * through here, so there is a single path to audit and a single place that retries.
 */
class AlertDispatcher(
    private val context: Context,
    private val repository: SmsRepository,
    private val sender: SmsSender,
) {

    /** Queue, then try immediately; anything that fails is picked up by the worker. */
    suspend fun send(alert: AlertComposer.Alert, now: Instant = Instant.now()): Int {
        val queued = repository.queue(alert, now)
        if (queued > 0) flush()
        return queued
    }

    /**
     * Send everything in the outbox. Returns true when nothing is left, which is what tells the
     * worker whether to retry.
     */
    suspend fun flush(now: Instant = Instant.now()): Boolean {
        var allSent = true
        for (text in repository.pending()) {
            if (text.attempts >= SmsRepository.MAX_ATTEMPTS) continue
            when (val outcome = sender.send(text.number, text.body)) {
                is SmsSender.Outcome.Sent -> repository.markSent(text.id, now)
                is SmsSender.Outcome.Failed -> {
                    repository.markAttempt(text.id, outcome.reason)
                    if (outcome.retryable) allSent = false
                }
            }
        }
        if (!allSent) SmsWorker.retrySoon(context)
        return allSent
    }
}

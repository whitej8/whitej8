package com.pillcheck.alarm

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import com.pillcheck.notify.Notifications
import java.time.Instant

/**
 * Exact alarms are the whole mechanism. Their phone is the only source of every alarm and every
 * text, so if an alarm does not fire, nothing happens at all.
 *
 * `setExactAndAllowWhileIdle` is the only API that fires reliably in Doze. It is rate-limited to
 * roughly one firing per app per 9 minutes while idle, which is why the alert delay has a 15
 * minute floor: a shorter repeat would be a number the app could not honour.
 */
class AlarmScheduler(private val context: Context) {

    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    val canScheduleExact: Boolean
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager?.canScheduleExactAlarms() == true
        } else {
            true
        }

    fun scheduleDoseDue(eventId: String, slotId: String, scheduledAt: Instant, at: Instant) =
        schedule(ACTION_DOSE_DUE, "due|$eventId", at, eventId, slotId, scheduledAt)

    /** The alarm that stops the alarm: the dose closes as Missed here. */
    fun scheduleMissedCutoff(eventId: String, slotId: String, scheduledAt: Instant, at: Instant) =
        schedule(ACTION_MISSED_CUTOFF, "cutoff|$eventId", at, eventId, slotId, scheduledAt)

    /** Pharmacy refill and organizer fill pop-ups, before the first dose of the day. */
    fun scheduleDailyReminders(at: Instant) {
        val manager = alarmManager ?: return
        val pending = pendingIntent(ACTION_DAILY_REMINDERS, "daily", null, null, null)
        setExact(manager, at, pending, ACTION_DAILY_REMINDERS)
    }

    fun cancelDose(eventId: String) {
        cancel(ACTION_DOSE_DUE, "due|$eventId")
        cancel(ACTION_MISSED_CUTOFF, "cutoff|$eventId")
    }

    /** Used by Take at home: stop the repeat but keep the cutoff. */
    fun cancelRepeat(eventId: String) = cancel(ACTION_DOSE_DUE, "due|$eventId")

    private fun schedule(
        action: String,
        key: String,
        at: Instant,
        eventId: String,
        slotId: String,
        scheduledAt: Instant,
    ) {
        val manager = alarmManager ?: return
        val pending = pendingIntent(action, key, eventId, slotId, scheduledAt)
        setExact(manager, at, pending, action)
    }

    private fun setExact(
        manager: AlarmManager,
        at: Instant,
        pending: PendingIntent,
        action: String,
    ) {
        runCatching {
            if (canScheduleExact) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), pending)
            } else {
                // Exact alarms revoked: still fire, just not to the second. Late rather than
                // absent is the right failure here.
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at.toEpochMilli(), pending)
            }
        }.onFailure { Log.w(TAG, "could not schedule $action at $at", it) }
    }

    private fun cancel(action: String, key: String) {
        val manager = alarmManager ?: return
        manager.cancel(pendingIntent(action, key, null, null, null))
    }

    private fun pendingIntent(
        action: String,
        key: String,
        eventId: String?,
        slotId: String?,
        scheduledAt: Instant?,
    ): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            this.action = action
            eventId?.let { putExtra(EXTRA_EVENT_ID, it) }
            slotId?.let { putExtra(EXTRA_SLOT_ID, it) }
            scheduledAt?.let { putExtra(EXTRA_SCHEDULED_AT, it.toEpochMilli()) }
        }
        return PendingIntent.getBroadcast(
            context,
            Notifications.notificationId("$action|$key"),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val TAG = "AlarmScheduler"

        const val ACTION_DOSE_DUE = "com.pillcheck.alarm.DOSE_DUE"
        const val ACTION_MISSED_CUTOFF = "com.pillcheck.alarm.MISSED_CUTOFF"
        const val ACTION_DAILY_REMINDERS = "com.pillcheck.alarm.DAILY_REMINDERS"

        const val EXTRA_EVENT_ID = "eventId"
        const val EXTRA_SLOT_ID = "slotId"
        const val EXTRA_SCHEDULED_AT = "scheduledAt"
    }
}

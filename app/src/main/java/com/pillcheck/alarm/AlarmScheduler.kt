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
 * Exact alarms are the whole mechanism. Both phones schedule from the same synced schedule, so
 * the watcher's T+delay alarm does not depend on the patient phone reporting anything.
 *
 * `setExactAndAllowWhileIdle` is the only API that fires reliably in Doze. It is rate-limited to
 * roughly one firing per app per 9 minutes while idle, which is fine: the minimum alert delay is
 * 5 minutes and real schedules use 30.
 */
class AlarmScheduler(private val context: Context) {

    private val alarmManager = context.getSystemService(AlarmManager::class.java)

    val canScheduleExact: Boolean
        get() = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            alarmManager?.canScheduleExactAlarms() == true
        } else {
            true
        }

    fun scheduleDoseDue(eventId: String, slotId: String, scheduledAt: Instant, at: Instant) {
        schedule(
            action = ACTION_DOSE_DUE,
            key = "due|$eventId",
            at = at,
            extras = mapOf(
                EXTRA_EVENT_ID to eventId,
                EXTRA_SLOT_ID to slotId,
                EXTRA_SCHEDULED_AT to scheduledAt.toEpochMilli(),
            ),
        )
    }

    /** The watcher phone's own late timer. */
    fun scheduleWatcherCheck(
        eventId: String,
        slotId: String,
        scheduledAt: Instant,
        at: Instant,
        escalation: Boolean = false,
    ) {
        schedule(
            action = if (escalation) ACTION_WATCHER_ESCALATE else ACTION_WATCHER_CHECK,
            key = "${if (escalation) "esc" else "watch"}|$eventId",
            at = at,
            extras = mapOf(
                EXTRA_EVENT_ID to eventId,
                EXTRA_SLOT_ID to slotId,
                EXTRA_SCHEDULED_AT to scheduledAt.toEpochMilli(),
            ),
        )
    }

    /** Latest a "Take at home" hold can run before the dose closes out anyway. */
    fun scheduleHardDeadline(eventId: String, slotId: String, scheduledAt: Instant, at: Instant) {
        schedule(
            action = ACTION_HARD_DEADLINE,
            key = "deadline|$eventId",
            at = at,
            extras = mapOf(
                EXTRA_EVENT_ID to eventId,
                EXTRA_SLOT_ID to slotId,
                EXTRA_SCHEDULED_AT to scheduledAt.toEpochMilli(),
            ),
        )
    }

    fun cancelDose(eventId: String) {
        listOf(
            ACTION_DOSE_DUE to "due|$eventId",
            ACTION_WATCHER_CHECK to "watch|$eventId",
            ACTION_WATCHER_ESCALATE to "esc|$eventId",
            ACTION_HARD_DEADLINE to "deadline|$eventId",
        ).forEach { (action, key) -> cancel(action, key) }
    }

    private fun schedule(
        action: String,
        key: String,
        at: Instant,
        extras: Map<String, Any>,
    ) {
        val manager = alarmManager ?: return
        val pending = pendingIntent(action, key, extras)
        val triggerAt = at.toEpochMilli()
        runCatching {
            if (canScheduleExact) {
                manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            } else {
                // Exact alarms revoked: still fire, just not to the second. The watcher's
                // alert is late rather than absent.
                manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAt, pending)
            }
        }.onFailure { Log.w(TAG, "could not schedule $action at $at", it) }
    }

    private fun cancel(action: String, key: String) {
        val manager = alarmManager ?: return
        manager.cancel(pendingIntent(action, key, emptyMap()))
    }

    private fun pendingIntent(
        action: String,
        key: String,
        extras: Map<String, Any>,
    ): PendingIntent {
        val intent = Intent(context, AlarmReceiver::class.java).apply {
            this.action = action
            extras.forEach { (k, v) ->
                when (v) {
                    is Long -> putExtra(k, v)
                    is Int -> putExtra(k, v)
                    is String -> putExtra(k, v)
                    is Boolean -> putExtra(k, v)
                }
            }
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
        const val ACTION_WATCHER_CHECK = "com.pillcheck.alarm.WATCHER_CHECK"
        const val ACTION_WATCHER_ESCALATE = "com.pillcheck.alarm.WATCHER_ESCALATE"
        const val ACTION_HARD_DEADLINE = "com.pillcheck.alarm.HARD_DEADLINE"

        const val EXTRA_EVENT_ID = "eventId"
        const val EXTRA_SLOT_ID = "slotId"
        const val EXTRA_SCHEDULED_AT = "scheduledAt"
    }
}

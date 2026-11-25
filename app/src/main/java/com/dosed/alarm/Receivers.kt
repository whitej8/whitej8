package com.dosed.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.dosed.DosedApp
import com.dosed.domain.DoseStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Every moment the schedule has to be looked at again.
 *
 * The work is done with `goAsync`, because opening a dose, closing one at its cutoff and
 * rescheduling the next wake all touch the database, and a receiver that returns before that
 * finishes is a dose that never opened.
 */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = DosedApp.from(context)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.coordinator.tick()
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_TICK = "com.dosed.TICK"
    }
}

/**
 * The actions on the alarm itself.
 *
 * Take now opens the camera and is what tapping the body does, so it is handled by the activity.
 * These are the two that change the alarm without opening anything.
 */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = DosedApp.from(context)
        val eventId = intent.getLongExtra(EXTRA_EVENT_ID, -1L)
        if (eventId < 0) return
        val action = intent.action ?: return
        val pending = goAsync()

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val log = app.database.doseLog()
                val event = log.event(eventId)
                if (event == null || event.status != DoseStatus.OPEN) {
                    app.notifications.cancelDose(eventId)
                    return@launch
                }
                val state = log.alarmState(eventId) ?: return@launch

                when (action) {
                    ACTION_DELAY -> {
                        // Quiet for one alert delay, then it sounds again. Repeatable until the
                        // cutoff, which is not moved by delaying.
                        val delay = app.settings.current().alertDelayMinutes
                            .coerceAtLeast(com.dosed.domain.DoseSchedule.MINIMUM_REPEAT_MINUTES)
                        val until = Instant.now().plusSeconds(delay * 60L).toEpochMilli()
                        log.putAlarmState(
                            state.copy(
                                delays = state.delays + 1,
                                nextAlarmUtcMillis = minOf(until, state.missedCutoffUtcMillis),
                            ),
                        )
                        app.notifications.cancelDose(eventId)
                    }

                    ACTION_AT_HOME -> {
                        // Held, not silenced: it sounds again every held-dose re-alarm while
                        // still away, and the cutoff still closes it (SPEC.md section 10).
                        val realarm = app.settings.current().heldRealarmHours
                        log.putAlarmState(
                            state.copy(
                                waitingForHome = true,
                                nextAlarmUtcMillis = minOf(
                                    Instant.now().plusSeconds(realarm * 3600L).toEpochMilli(),
                                    state.missedCutoffUtcMillis,
                                ),
                            ),
                        )
                        app.notifications.cancelDose(eventId)
                        app.home.startWatchingIfWaiting()
                    }

                    ACTION_REPOST -> Unit // The tick below puts it straight back.
                }
                app.coordinator.tick()
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val EXTRA_EVENT_ID = "eventId"
        const val ACTION_DELAY = "com.dosed.DELAY"
        const val ACTION_AT_HOME = "com.dosed.AT_HOME"

        /** An ongoing notification can be swiped away on Android 14, so it goes straight back. */
        const val ACTION_REPOST = "com.dosed.REPOST"
    }
}

/**
 * Alarms do not survive a reboot, a clock change or an update, so they are rebuilt. Without this
 * a phone that restarts overnight simply never reminds anyone again.
 */
class RescheduleReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val app = DosedApp.from(context)
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.coordinator.tick()
            } finally {
                pending.finish()
            }
        }
    }
}

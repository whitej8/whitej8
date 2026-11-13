package com.pillcheck.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.pillcheck.PillCheckApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant

/**
 * Where every exact alarm lands. The work is short but it is still database work, so the
 * broadcast is held open with `goAsync` rather than blocking the main thread.
 */
class AlarmReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val coordinator = PillCheckApp.graph(context).coordinator
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.Default).launch {
            try {
                when (action) {
                    AlarmScheduler.ACTION_DAILY_REMINDERS -> coordinator.onDailyReminders()

                    AlarmScheduler.ACTION_DOSE_DUE -> {
                        val (eventId, slotId, scheduledAt) = extras(intent) ?: return@launch
                        coordinator.onDoseDue(eventId, slotId, scheduledAt)
                    }

                    AlarmScheduler.ACTION_MISSED_CUTOFF -> {
                        val (eventId, _, _) = extras(intent) ?: return@launch
                        coordinator.onMissedCutoff(eventId)
                    }

                    else -> Log.w(TAG, "unknown alarm action $action")
                }
            } catch (t: Throwable) {
                Log.e(TAG, "alarm handling failed for $action", t)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private fun extras(intent: Intent): Triple<String, String, Instant>? {
        val eventId = intent.getStringExtra(AlarmScheduler.EXTRA_EVENT_ID) ?: return null
        val slotId = intent.getStringExtra(AlarmScheduler.EXTRA_SLOT_ID) ?: return null
        val scheduledAt = intent.getLongExtra(AlarmScheduler.EXTRA_SCHEDULED_AT, 0L)
            .takeIf { it > 0 }?.let(Instant::ofEpochMilli) ?: return null
        return Triple(eventId, slotId, scheduledAt)
    }

    private companion object {
        const val TAG = "AlarmReceiver"
    }
}

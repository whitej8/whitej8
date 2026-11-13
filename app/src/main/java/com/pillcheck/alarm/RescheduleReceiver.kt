package com.pillcheck.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.pillcheck.PillCheckApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Exact alarms do not survive a reboot, a clock change or an app update, so the whole set is
 * rebuilt from the prescription on each of those. Registered for BOOT_COMPLETED, TIME_SET,
 * TIMEZONE_CHANGED and MY_PACKAGE_REPLACED.
 */
class RescheduleReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        Log.i(TAG, "rebuilding alarms after ${intent.action}")
        val graph = PillCheckApp.graph(context)
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                graph.notifications.ensureChannels()
                graph.coordinator.rescheduleAll()
            } catch (t: Throwable) {
                Log.e(TAG, "reschedule failed", t)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val TAG = "RescheduleReceiver"
    }
}

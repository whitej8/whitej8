package com.pillcheck.alarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.pillcheck.MainActivity
import com.pillcheck.PillCheckApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** The three alarm buttons, "I'm home", the pop-up Dismiss, and the swipe-away repost. */
class NotificationActionReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val graph = PillCheckApp.graph(context)

        if (action == ACTION_TAKE_NOW) {
            // Straight to the camera: one tap and under 15 seconds is the whole design goal.
            val eventId = intent.getStringExtra(EXTRA_EVENT_ID) ?: return
            context.startActivity(MainActivity.captureIntent(context, eventId))
            return
        }

        if (action == ACTION_DISMISS) {
            intent.getStringExtra(EXTRA_KEY)?.let(graph.notifications::cancel)
            return
        }

        val eventId = intent.getStringExtra(EXTRA_EVENT_ID) ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                when (action) {
                    ACTION_DELAY -> graph.coordinator.onDelay(eventId)
                    ACTION_TAKE_AT_HOME -> graph.coordinator.onTakeAtHome(eventId)
                    ACTION_IM_HOME -> graph.coordinator.onHomeArrival()
                    ACTION_REPOST -> graph.coordinator.onRepostRequested(eventId)
                    else -> Log.w(TAG, "unknown notification action $action")
                }
            } catch (t: Throwable) {
                Log.e(TAG, "action $action failed", t)
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        private const val TAG = "NotificationAction"

        const val ACTION_TAKE_NOW = "com.pillcheck.action.TAKE_NOW"
        const val ACTION_DELAY = "com.pillcheck.action.DELAY"
        const val ACTION_TAKE_AT_HOME = "com.pillcheck.action.TAKE_AT_HOME"
        const val ACTION_IM_HOME = "com.pillcheck.action.IM_HOME"
        const val ACTION_REPOST = "com.pillcheck.action.REPOST"
        const val ACTION_DISMISS = "com.pillcheck.action.DISMISS"

        const val EXTRA_EVENT_ID = "eventId"
        const val EXTRA_KEY = "key"
    }
}

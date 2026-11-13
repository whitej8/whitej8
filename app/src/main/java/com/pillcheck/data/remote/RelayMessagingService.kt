package com.pillcheck.data.remote

import android.util.Log
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.pillcheck.PillCheckApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * FCM keeps the watcher phone's cache warm so its T+delay alarm usually finds the answer
 * locally. It is an optimisation, never the mechanism: if no push ever arrives, the alarm reads
 * the cache, then queries Firestore once, then alerts.
 *
 * Data messages only -- the payload is a dose event, the same allow-listed fields
 * [RelayPayloads] produces. Photos are not in it and never will be.
 */
class RelayMessagingService : FirebaseMessagingService() {

    private val scope = CoroutineScope(Dispatchers.Default)

    override fun onNewToken(token: String) {
        val graph = PillCheckApp.graph(this)
        scope.launch { runCatching { graph.household.registerToken(token) } }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        if (data.isEmpty()) return
        val graph = PillCheckApp.graph(this)
        scope.launch {
            runCatching { graph.coordinator.applyRelayEvent(coerce(data)) }
                .onFailure { Log.w(TAG, "could not apply pushed event", it) }
        }
    }

    /** FCM data values are all strings; the event fields that are numbers are parsed back. */
    private fun coerce(data: Map<String, String>): Map<String, Any?> = data.mapValues { (key, raw) ->
        when (key) {
            "scheduledAt", "loggedAt", "serverTime", "deviceTime", "hardDeadlineAt",
            "homeArrivalAt", "lateMinutes",
            -> raw.toLongOrNull()
            else -> raw
        }
    }

    private companion object {
        const val TAG = "RelayMessaging"
    }
}

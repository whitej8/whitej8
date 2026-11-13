package com.pillcheck.home

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import com.pillcheck.PillCheckApp
import com.pillcheck.domain.Place
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class GeofenceReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val event = GeofencingEvent.fromIntent(intent) ?: return
        if (event.hasError()) {
            Log.w(TAG, "geofence error ${event.errorCode}")
            return
        }
        if (event.geofenceTransition != Geofence.GEOFENCE_TRANSITION_DWELL) return
        val ids = event.triggeringGeofences?.map { it.requestId }.orEmpty()
        val graph = PillCheckApp.graph(context)
        val pendingResult = goAsync()

        CoroutineScope(Dispatchers.Default).launch {
            try {
                // Arriving at real home is also what ends a "return home" trip.
                if (Place.HOME_ID in ids) graph.travel.onArrivedHome()
                graph.coordinator.onHomeArrival()
            } catch (t: Throwable) {
                Log.e(TAG, "geofence handling failed", t)
            } finally {
                pendingResult.finish()
            }
        }
    }

    private companion object {
        const val TAG = "GeofenceReceiver"
    }
}

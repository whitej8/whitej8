package com.pillcheck.home

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingEvent
import com.pillcheck.PillCheckApp
import com.pillcheck.data.repo.HomeRepository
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
        val dwelled = event.geofenceTransition == Geofence.GEOFENCE_TRANSITION_DWELL
        val ids = event.triggeringGeofences?.map { it.requestId } ?: emptyList()
        val graph = PillCheckApp.graph(context)
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                if (dwelled) {
                    // Back near real home ends any trip home that is still set.
                    if (ids.contains(HomeRepository.REAL_HOME_ID)) {
                        graph.homes.endTripHomes()
                        graph.tripHomes.syncFences()
                    }
                    graph.coordinator.onHomeArrival()
                }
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

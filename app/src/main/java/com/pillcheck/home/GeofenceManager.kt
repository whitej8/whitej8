package com.pillcheck.home

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.util.Log
import com.google.android.gms.location.Geofence
import com.google.android.gms.location.GeofencingClient
import com.google.android.gms.location.GeofencingRequest
import com.google.android.gms.location.LocationServices
import com.pillcheck.data.repo.HomeRepository
import com.pillcheck.domain.HomePlace
import kotlinx.coroutines.tasks.await

/**
 * Geofence is the backup signal, not the primary one: 1-5 minutes to fire, and it needs a dwell
 * so a drive-by past the house does not count as arriving.
 */
class GeofenceManager(
    private val context: Context,
    private val homes: HomeRepository,
) {

    private val client: GeofencingClient by lazy {
        LocationServices.getGeofencingClient(context)
    }

    @SuppressLint("MissingPermission")
    suspend fun syncFences() {
        val places = homes.activeHomes().filter { it.latitude != null && it.longitude != null }
        runCatching { client.removeGeofences(pendingIntent()).await() }
        if (places.isEmpty()) return
        val request = GeofencingRequest.Builder()
            .setInitialTrigger(
                GeofencingRequest.INITIAL_TRIGGER_ENTER or GeofencingRequest.INITIAL_TRIGGER_DWELL,
            )
            .addGeofences(places.map(::buildFence))
            .build()
        runCatching { client.addGeofences(request, pendingIntent()).await() }
            .onFailure { Log.w(TAG, "could not register geofences", it) }
    }

    @SuppressLint("MissingPermission")
    suspend fun clearFences() {
        runCatching { client.removeGeofences(pendingIntent()).await() }
    }

    private fun buildFence(place: HomePlace): Geofence = Geofence.Builder()
        .setRequestId(place.id)
        .setCircularRegion(place.latitude!!, place.longitude!!, place.radiusMeters)
        .setExpirationDuration(Geofence.NEVER_EXPIRE)
        .setLoiteringDelay(DWELL_MILLIS)
        .setTransitionTypes(Geofence.GEOFENCE_TRANSITION_DWELL or Geofence.GEOFENCE_TRANSITION_EXIT)
        .build()

    private fun pendingIntent(): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, GeofenceReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

    private companion object {
        const val TAG = "GeofenceManager"
        const val REQUEST_CODE = 4711
        const val DWELL_MILLIS = 2 * 60 * 1000
    }
}

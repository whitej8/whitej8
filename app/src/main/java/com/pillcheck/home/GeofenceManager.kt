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
import com.pillcheck.data.repo.PlacesRepository
import com.pillcheck.domain.Place
import kotlinx.coroutines.tasks.await
import java.time.LocalDate

/**
 * The backup signal, not the primary one: 1 to 5 minutes to fire, and it needs a dwell so
 * driving past the house does not count as arriving.
 */
class GeofenceManager(
    private val context: Context,
    private val places: PlacesRepository,
) {

    private val client: GeofencingClient by lazy { LocationServices.getGeofencingClient(context) }

    @SuppressLint("MissingPermission")
    suspend fun sync(today: LocalDate = LocalDate.now()) {
        val pinned = places.active(today).filter { it.latitude != null && it.longitude != null }
        runCatching { client.removeGeofences(pendingIntent()).await() }
        if (pinned.isEmpty()) return
        val request = GeofencingRequest.Builder()
            .setInitialTrigger(
                GeofencingRequest.INITIAL_TRIGGER_ENTER or GeofencingRequest.INITIAL_TRIGGER_DWELL,
            )
            .addGeofences(pinned.map(::fence))
            .build()
        runCatching { client.addGeofences(request, pendingIntent()).await() }
            .onFailure { Log.w(TAG, "could not register geofences", it) }
    }

    @SuppressLint("MissingPermission")
    suspend fun clear() {
        runCatching { client.removeGeofences(pendingIntent()).await() }
    }

    private fun fence(place: Place): Geofence = Geofence.Builder()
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

        /** 2 minutes, so a drive-by does not read as arriving home. */
        const val DWELL_MILLIS = 2 * 60 * 1000
    }
}

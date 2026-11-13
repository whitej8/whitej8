package com.pillcheck.home

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.pillcheck.data.prefs.SettingsStore
import com.pillcheck.data.repo.PlacesRepository
import com.pillcheck.domain.Place
import com.pillcheck.domain.TravelEnd
import kotlinx.coroutines.tasks.await
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Travel mode, driven by a GPS check each time she opens the app or acts on a dose alarm.
 *
 * The sequence the spec describes is a short conversation, so it is modelled as one: each call
 * to [evaluate] returns the next thing to ask, and the UI asks exactly that. Saying no parks the
 * question for a week at that location.
 *
 * Travel homes match the Wi-Fi *name*, not the router id, because hotels serve one name from
 * many access points. Real home stays saved throughout.
 */
class TravelMode(
    private val context: Context,
    private val places: PlacesRepository,
    private val settings: SettingsStore,
    private val geofences: GeofenceManager,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {

    sealed interface Prompt {
        data object None : Prompt

        /** "Are you traveling?" */
        data class AskTraveling(val milesFromHome: Int) : Prompt

        /** "Set this as home for now?" */
        data class AskSetHome(val wifiSsid: String?) : Prompt

        /** "When do you return home, or move to your next location?" */
        data object AskEnd : Prompt

        /** "At your next location? Set new home network." */
        data object AskNextLocation : Prompt
    }

    suspend fun evaluate(now: Instant = Instant.now()): Prompt {
        val today = LocalDate.now(zone())

        if (settings.isTravelMode()) {
            val travelHome = places.travelHome()
            return when {
                travelHome == null -> Prompt.AskSetHome(HomePresence(context, places).currentWifi()?.ssid)
                travelHome.endDate == null -> Prompt.AskEnd
                travelHome.endKind == TravelEnd.NEXT_LOCATION &&
                    !today.isBefore(travelHome.endDate) -> Prompt.AskNextLocation
                else -> Prompt.None
            }
        }

        val location = lastLocation() ?: return Prompt.None
        val miles = places.milesFromHome(location.latitude, location.longitude)
            ?: return Prompt.None
        if (miles < settings.current().travelDistanceMiles) return Prompt.None
        val ssid = HomePresence(context, places).currentWifi()?.ssid
        if (!places.shouldAskAboutTravel(location.latitude, location.longitude, ssid, now)) {
            return Prompt.None
        }
        return Prompt.AskTraveling(miles.toInt())
    }

    /** "No": do not ask again at this location for a week. */
    suspend fun declineTraveling(now: Instant = Instant.now()) {
        val location = lastLocation() ?: return
        val ssid = HomePresence(context, places).currentWifi()?.ssid
        places.recordTravelPrompt(location.latitude, location.longitude, ssid, true, now)
    }

    suspend fun acceptTraveling(now: Instant = Instant.now()) {
        settings.setTravelMode(true)
        val location = lastLocation() ?: return
        val ssid = HomePresence(context, places).currentWifi()?.ssid
        places.recordTravelPrompt(location.latitude, location.longitude, ssid, false, now)
    }

    /** One tap saves the current Wi-Fi network and a location pin as the travel home. */
    suspend fun setCurrentAsTravelHome(label: String? = null): Place? {
        val location = lastLocation()
        val ssid = HomePresence(context, places).currentWifi()?.ssid
        if (location == null && ssid == null) return null
        val place = places.saveTravelHome(
            label = label ?: ssid ?: "Where I'm staying",
            wifiSsid = ssid,
            latitude = location?.latitude,
            longitude = location?.longitude,
            endDate = null,
            endKind = null,
        )
        geofences.sync(LocalDate.now(zone()))
        return place
    }

    suspend fun setEnd(kind: TravelEnd, date: LocalDate) {
        places.setTravelEnd(date, kind)
    }

    /**
     * Arriving at real home is what actually ends a "return home" trip -- the date only makes
     * the app start watching for it.
     */
    suspend fun onArrivedHome() {
        if (!settings.isTravelMode()) return
        val travelHome = places.travelHome()
        val endDate = travelHome?.endDate
        val returning = travelHome?.endKind == TravelEnd.RETURN_HOME
        val today = LocalDate.now(zone())
        if (travelHome == null || (returning && endDate != null && !today.isBefore(endDate))) {
            endTravelMode()
        }
    }

    suspend fun endTravelMode() {
        places.clearTravelHomes()
        settings.setTravelMode(false)
        geofences.sync(LocalDate.now(zone()))
    }

    @SuppressLint("MissingPermission")
    suspend fun lastLocation(): Location? {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return null
        return runCatching {
            LocationServices.getFusedLocationProviderClient(context).lastLocation.await()
        }.onFailure { Log.w(TAG, "no last location", it) }.getOrNull()
    }

    suspend fun syncFences() = geofences.sync(LocalDate.now(zone()))

    private companion object {
        const val TAG = "TravelMode"
    }
}

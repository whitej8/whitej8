package com.pillcheck.home

import android.Manifest
import android.annotation.SuppressLint
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.pillcheck.data.prefs.SettingsStore
import com.pillcheck.data.repo.HomeRepository
import com.pillcheck.domain.HomePlace
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.tasks.await
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.TemporalAdjusters

/**
 * On a trip, "home" becomes wherever she is staying: one tap, expires on its own, real home
 * stays active the whole time.
 *
 * Trip homes match the Wi-Fi **name** rather than the router id, because a hotel serves one
 * SSID from many access points. Like real home, they never leave her phone.
 */
class TripHomeManager(
    private val context: Context,
    private val homes: HomeRepository,
    private val settings: SettingsStore,
) {

    private val geofences = GeofenceManager(context, homes)

    suspend fun syncFences() = geofences.syncFences()

    /**
     * Auto prompt: 50+ miles from home, a Wi-Fi network she has not been asked about, at most
     * one prompt a day.
     */
    suspend fun maybePromptForTrip(ssid: String) {
        val location = lastLocation()
        val shouldAsk = homes.shouldPromptForTrip(ssid, location?.latitude, location?.longitude)
        if (!shouldAsk) return
        val until = defaultTripEnd()
        com.pillcheck.notify.Notifications(context).showTripPrompt(
            ssid = ssid,
            until = until,
        )
        homes.recordPrompt(ssid, dismissed = false)
    }

    /** She tapped "Use as home". */
    suspend fun acceptTripPrompt(ssid: String, until: Instant = defaultTripEnd()): HomePlace {
        val location = lastLocation()
        val place = homes.saveTripHome(
            label = ssid,
            wifiSsid = ssid,
            latitude = location?.latitude,
            longitude = location?.longitude,
            expiresAt = until,
        )
        syncFences()
        return place
    }

    /** "Set current location as home" from the Take at home menu. */
    suspend fun setCurrentLocationAsTripHome(label: String, until: Instant): HomePlace? {
        val location = lastLocation()
        val wifi = HomePresence(context, homes).currentWifi()
        if (location == null && wifi?.ssid == null) return null
        val place = homes.saveTripHome(
            label = label,
            wifiSsid = wifi?.ssid,
            latitude = location?.latitude,
            longitude = location?.longitude,
            expiresAt = until,
        )
        syncFences()
        return place
    }

    /**
     * Optional: hotel and Airbnb reservations that Gmail puts on her Google Calendar carry an
     * address and dates. Geocode the address and use it as a trip home for the stay.
     */
    @SuppressLint("MissingPermission")
    suspend fun importFromCalendar(now: Instant = Instant.now()): List<HomePlace> {
        if (!settings.calendarTripHomes.first()) return emptyList()
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR)
            != PackageManager.PERMISSION_GRANTED
        ) {
            return emptyList()
        }
        val zone = ZoneId.systemDefault()
        val from = now.toEpochMilli()
        val to = now.plusSeconds(60L * 60 * 24 * 60).toEpochMilli()
        val uri = CalendarContract.Instances.CONTENT_URI.buildUpon().let { builder ->
            ContentUris.appendId(builder, from)
            ContentUris.appendId(builder, to)
            builder.build()
        }
        val projection = arrayOf(
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
        )
        val created = mutableListOf<HomePlace>()
        runCatching {
            context.contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    val title = cursor.getString(0).orEmpty()
                    val address = cursor.getString(1).orEmpty()
                    val begin = cursor.getLong(2)
                    val end = cursor.getLong(3)
                    if (address.isBlank()) continue
                    if (!looksLikeStay(title)) continue
                    val point = geocode(address) ?: continue
                    created += homes.saveTripHome(
                        label = title.ifBlank { "Trip" },
                        wifiSsid = null,
                        latitude = point.first,
                        longitude = point.second,
                        expiresAt = Instant.ofEpochMilli(end.coerceAtLeast(begin))
                            .atZone(zone).toLocalDate().plusDays(1)
                            .atStartOfDay(zone).toInstant(),
                    )
                }
            }
        }.onFailure { Log.w(TAG, "calendar import failed", it) }
        if (created.isNotEmpty()) syncFences()
        return created
    }

    private fun looksLikeStay(title: String): Boolean {
        val lower = title.lowercase()
        return STAY_HINTS.any { lower.contains(it) }
    }

    @Suppress("DEPRECATION")
    private fun geocode(address: String): Pair<Double, Double>? = runCatching {
        Geocoder(context).getFromLocationName(address, 1)
            ?.firstOrNull()
            ?.let { it.latitude to it.longitude }
    }.getOrNull()

    @SuppressLint("MissingPermission")
    private suspend fun lastLocation(): Location? {
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) return null
        return runCatching {
            LocationServices.getFusedLocationProviderClient(context).lastLocation.await()
        }.onFailure { Log.w(TAG, "no last location", it) }.getOrNull()
    }

    companion object {
        private const val TAG = "TripHomeManager"

        private val STAY_HINTS = listOf(
            "hotel", "airbnb", "inn", "resort", "reservation", "check-in", "check in",
            "stay at", "lodge", "vrbo", "motel", "guesthouse",
        )

        /** "Use as home until Sunday": the end of the coming weekend, local time. */
        fun defaultTripEnd(zone: ZoneId = ZoneId.systemDefault()): Instant {
            val sunday = LocalDate.now(zone)
                .with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
            return sunday.atTime(LocalTime.of(23, 59)).atZone(zone).toInstant()
        }
    }
}

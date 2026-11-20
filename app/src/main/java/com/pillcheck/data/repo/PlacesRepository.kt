package com.pillcheck.data.repo

import com.pillcheck.data.local.PlaceDao
import com.pillcheck.data.local.TravelPromptEntity
import com.pillcheck.domain.Place
import com.pillcheck.domain.TravelEnd
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.time.LocalDate
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Home and the travel home. Both live only on their phone: nothing about where they are ever goes
 * into a text, the log or an export.
 */
class PlacesRepository(private val dao: PlaceDao) {

    fun observe(): Flow<List<Place>> = dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    suspend fun home(): Place? = dao.home()?.toDomain()

    suspend fun travelHome(): Place? = dao.travelHome()?.toDomain()

    suspend fun active(today: LocalDate): List<Place> =
        dao.all().map { it.toDomain() }.filter { it.isActive(today) }

    suspend fun saveHome(
        wifiSsid: String?,
        wifiBssid: String?,
        latitude: Double?,
        longitude: Double?,
    ) {
        val existing = dao.home()?.toDomain()
        dao.upsert(
            Place(
                id = Place.HOME_ID,
                label = "Home",
                wifiSsid = wifiSsid ?: existing?.wifiSsid,
                wifiBssid = wifiBssid ?: existing?.wifiBssid,
                latitude = latitude ?: existing?.latitude,
                longitude = longitude ?: existing?.longitude,
                bluetoothDeviceAddress = existing?.bluetoothDeviceAddress,
                isTravel = false,
            ).toEntity(),
        )
    }

    suspend fun saveBluetoothHome(address: String) {
        val existing = dao.home()?.toDomain() ?: return
        dao.upsert(existing.copy(bluetoothDeviceAddress = address).toEntity())
    }

    /**
     * The travel home matches the Wi-Fi *name*, not the router id, because a hotel serves one
     * network name from dozens of access points. Real home stays saved throughout.
     */
    suspend fun saveTravelHome(
        label: String,
        wifiSsid: String?,
        latitude: Double?,
        longitude: Double?,
        endDate: LocalDate?,
        endKind: TravelEnd?,
    ): Place {
        dao.clearTravelHomes()
        val place = Place(
            id = "travel-${UUID.randomUUID()}",
            label = label,
            wifiSsid = wifiSsid,
            wifiBssid = null,
            latitude = latitude,
            longitude = longitude,
            isTravel = true,
            endDate = endDate,
            endKind = endKind,
        )
        dao.upsert(place.toEntity())
        return place
    }

    suspend fun setTravelEnd(endDate: LocalDate, endKind: TravelEnd) {
        val existing = dao.travelHome()?.toDomain() ?: return
        dao.upsert(existing.copy(endDate = endDate, endKind = endKind).toEntity())
    }

    suspend fun clearTravelHomes() = dao.clearTravelHomes()

    suspend fun delete(id: String) = dao.delete(id)

    /** The active place their current Wi-Fi identifies, or null. */
    suspend fun matchingWifi(ssid: String?, bssid: String?, today: LocalDate): Place? =
        active(today).firstOrNull { it.matchesWifi(ssid, bssid) }

    suspend fun within(latitude: Double, longitude: Double, today: LocalDate): Place? =
        active(today).firstOrNull { place ->
            val lat = place.latitude ?: return@firstOrNull false
            val lon = place.longitude ?: return@firstOrNull false
            distanceMeters(latitude, longitude, lat, lon) <= place.radiusMeters
        }

    suspend fun milesFromHome(latitude: Double, longitude: Double): Double? {
        val home = dao.home()?.toDomain() ?: return null
        val lat = home.latitude ?: return null
        val lon = home.longitude ?: return null
        return distanceMeters(latitude, longitude, lat, lon) / METERS_PER_MILE
    }

    suspend fun isNearHome(latitude: Double, longitude: Double): Boolean {
        val home = dao.home()?.toDomain() ?: return false
        val lat = home.latitude ?: return false
        val lon = home.longitude ?: return false
        return distanceMeters(latitude, longitude, lat, lon) <= home.radiusMeters * 4
    }

    // ------------------------------------------------------------------ travel prompt

    /**
     * "No" means no prompt again at this location for a week. Locations are keyed to a coarse
     * grid (about 10 km) plus the Wi-Fi name, so the same hotel does not ask twice.
     */
    suspend fun shouldAskAboutTravel(
        latitude: Double,
        longitude: Double,
        ssid: String?,
        now: Instant,
    ): Boolean {
        val prompt = dao.prompt(locationKey(latitude, longitude, ssid)) ?: return true
        val until = prompt.declinedUntil ?: return true
        return now.toEpochMilli() >= until
    }

    suspend fun recordTravelPrompt(
        latitude: Double,
        longitude: Double,
        ssid: String?,
        declined: Boolean,
        now: Instant,
    ) {
        dao.upsertPrompt(
            TravelPromptEntity(
                locationKey = locationKey(latitude, longitude, ssid),
                promptedAt = now.toEpochMilli(),
                declinedUntil = if (declined) {
                    now.plusMillis(DECLINE_DAYS * 24L * 60 * 60 * 1000).toEpochMilli()
                } else {
                    null
                },
            ),
        )
    }

    fun locationKey(latitude: Double, longitude: Double, ssid: String?): String {
        val lat = (latitude * GRID).roundToInt()
        val lon = (longitude * GRID).roundToInt()
        return "$lat:$lon:${ssid?.lowercase().orEmpty()}"
    }

    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_M * atan2(sqrt(a), sqrt(1 - a))
    }

    companion object {
        const val METERS_PER_MILE = 1609.344
        private const val EARTH_RADIUS_M = 6_371_000.0

        /** 0.1 degrees is roughly 11 km: one hotel, one key. */
        private const val GRID = 10.0
        private const val DECLINE_DAYS = 7L
    }
}

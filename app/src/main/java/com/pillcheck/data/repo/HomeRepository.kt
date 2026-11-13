package com.pillcheck.data.repo

import com.pillcheck.data.local.HomeDao
import com.pillcheck.data.local.TripPromptEntity
import com.pillcheck.data.prefs.SettingsStore
import com.pillcheck.domain.HomePlace
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Duration
import java.time.Instant
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Home and trip homes. Both live only on her phone: the watcher phone is told status and a due
 * time, never a place.
 */
class HomeRepository(
    private val dao: HomeDao,
    private val settings: SettingsStore,
) {

    companion object {
        const val REAL_HOME_ID = "home"
        const val TRIP_PROMPT_DISTANCE_METERS = 80_467.0 // 50 miles
        const val DEFAULT_GEOFENCE_RADIUS_M = 150f
        private const val EARTH_RADIUS_M = 6_371_000.0
    }

    fun observeHomes(): Flow<List<HomePlace>> =
        dao.observeAll().map { rows -> rows.map { it.toDomain() } }

    suspend fun realHome(): HomePlace? = dao.realHome()?.toDomain()

    suspend fun saveRealHome(
        wifiSsid: String?,
        wifiBssid: String?,
        latitude: Double?,
        longitude: Double?,
    ) {
        dao.upsert(
            HomePlace(
                id = REAL_HOME_ID,
                label = "Home",
                wifiSsid = wifiSsid,
                wifiBssid = wifiBssid,
                latitude = latitude,
                longitude = longitude,
                radiusMeters = DEFAULT_GEOFENCE_RADIUS_M,
                isTrip = false,
            ).toEntity(),
        )
        settings.setHomeConfigured(true)
    }

    suspend fun saveBluetoothHome(deviceAddress: String) {
        val existing = dao.realHome()?.toDomain() ?: return
        dao.upsert(existing.copy(bluetoothDeviceAddress = deviceAddress).toEntity())
    }

    /**
     * Trip home: matched on the Wi-Fi name rather than the router id, because a hotel serves
     * one SSID from many access points. Expires on its own.
     */
    suspend fun saveTripHome(
        label: String,
        wifiSsid: String?,
        latitude: Double?,
        longitude: Double?,
        expiresAt: Instant,
    ): HomePlace {
        val place = HomePlace(
            id = "trip-${UUID.randomUUID()}",
            label = label,
            wifiSsid = wifiSsid,
            wifiBssid = null,
            latitude = latitude,
            longitude = longitude,
            radiusMeters = DEFAULT_GEOFENCE_RADIUS_M,
            isTrip = true,
            expiresAt = expiresAt,
        )
        dao.upsert(place.toEntity())
        return place
    }

    suspend fun delete(id: String) = dao.delete(id)

    suspend fun purgeExpired(now: Instant = Instant.now()) =
        dao.purgeExpiredTrips(now.toEpochMilli())

    suspend fun activeHomes(now: Instant = Instant.now()): List<HomePlace> =
        dao.all().map { it.toDomain() }.filter { it.isActive(now) }

    /** True when the phone's current Wi-Fi identifies any active home. */
    suspend fun matchesHomeWifi(
        ssid: String?,
        bssid: String?,
        now: Instant = Instant.now(),
    ): HomePlace? = activeHomes(now).firstOrNull { it.matchesWifi(ssid, bssid) }

    suspend fun homeWithin(
        latitude: Double,
        longitude: Double,
        now: Instant = Instant.now(),
    ): HomePlace? = activeHomes(now).firstOrNull { place ->
        val lat = place.latitude ?: return@firstOrNull false
        val lon = place.longitude ?: return@firstOrNull false
        distanceMeters(latitude, longitude, lat, lon) <= place.radiusMeters
    }

    /**
     * Auto prompt rule from the spec: 50+ miles from real home, a Wi-Fi network she has not
     * been asked about, and at most one prompt per day.
     */
    suspend fun shouldPromptForTrip(
        ssid: String,
        latitude: Double?,
        longitude: Double?,
        now: Instant = Instant.now(),
    ): Boolean {
        if (activeHomes(now).any { it.wifiSsid.equals(ssid, ignoreCase = true) }) return false
        if (dao.prompt(ssid) != null) return false
        dao.lastPromptAt()?.let { last ->
            if (Duration.between(Instant.ofEpochMilli(last), now) < Duration.ofDays(1)) return false
        }
        val home = dao.realHome()?.toDomain() ?: return false
        val homeLat = home.latitude ?: return false
        val homeLon = home.longitude ?: return false
        if (latitude == null || longitude == null) return false
        return distanceMeters(latitude, longitude, homeLat, homeLon) >= TRIP_PROMPT_DISTANCE_METERS
    }

    suspend fun recordPrompt(ssid: String, dismissed: Boolean, now: Instant = Instant.now()) {
        dao.upsertPrompt(TripPromptEntity(ssid, now.toEpochMilli(), dismissed))
    }

    /** True once she is back near real home, which also ends any trip home. */
    suspend fun isNearRealHome(latitude: Double, longitude: Double): Boolean {
        val home = dao.realHome()?.toDomain() ?: return false
        val lat = home.latitude ?: return false
        val lon = home.longitude ?: return false
        return distanceMeters(latitude, longitude, lat, lon) <= home.radiusMeters * 4
    }

    suspend fun endTripHomes() {
        dao.all().filter { it.isTrip }.forEach { dao.delete(it.id) }
    }

    fun distanceMeters(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * EARTH_RADIUS_M * atan2(sqrt(a), sqrt(1 - a))
    }
}

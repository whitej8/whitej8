package com.pillcheck.home

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import androidx.core.content.ContextCompat
import com.pillcheck.data.repo.PlacesRepository
import com.pillcheck.domain.Place
import java.time.LocalDate
import java.time.ZoneId

/**
 * "Am I at home right now?" Wi-Fi is the primary signal: it answers within seconds of their phone
 * joining the router, and home is matched by router ID so a neighbour's identically named
 * network does not count.
 *
 * Reading Wi-Fi identity on Android 10+ needs location permission, which is why setup asks for
 * it when they set home and not before. Without it this returns null and the app falls back to
 * the geofence and the manual "I'm home" button.
 */
class HomePresence(
    private val context: Context,
    private val places: PlacesRepository,
    private val zone: () -> ZoneId = { ZoneId.systemDefault() },
) {

    data class WifiIdentity(val ssid: String?, val bssid: String?)

    val hasLocationPermission: Boolean
        get() = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED

    @SuppressLint("MissingPermission")
    fun currentWifi(): WifiIdentity? {
        if (!hasLocationPermission) return null
        val manager = context.applicationContext.getSystemService(WifiManager::class.java)
            ?: return null
        @Suppress("DEPRECATION")
        val info = runCatching { manager.connectionInfo }.getOrNull() ?: return null
        val ssid = info.ssid?.trim('"')?.takeIf { it.isNotBlank() && it != "<unknown ssid>" }
        val bssid = info.bssid?.takeIf { it.isNotBlank() && it != "02:00:00:00:00:00" }
        if (ssid == null && bssid == null) return null
        return WifiIdentity(ssid, bssid)
    }

    suspend fun matchedPlace(today: LocalDate = LocalDate.now(zone())): Place? {
        val wifi = currentWifi() ?: return null
        return places.matchingWifi(wifi.ssid, wifi.bssid, today)
    }

    /**
     * Take at home is offered only when they are away. With no home set, or no readable Wi-Fi
     * identity, the button is hidden rather than offered misleadingly.
     */
    suspend fun isAwayFromHome(today: LocalDate = LocalDate.now(zone())): Boolean {
        if (places.active(today).isEmpty()) return false
        val wifi = currentWifi() ?: return false
        return places.matchingWifi(wifi.ssid, wifi.bssid, today) == null
    }
}

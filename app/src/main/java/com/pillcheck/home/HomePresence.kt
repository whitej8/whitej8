package com.pillcheck.home

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import androidx.core.content.ContextCompat
import com.pillcheck.data.repo.HomeRepository
import com.pillcheck.domain.HomePlace

/**
 * "Am I at home right now?" Wi-Fi is the primary signal: it answers within seconds of her phone
 * joining the router, and real home is matched by BSSID so a neighbour's identically named
 * network does not count.
 *
 * Reading Wi-Fi identity on Android 10+ requires location permission, which is why setup asks
 * for "Allow all the time" when home is configured. Without it this returns null and the app
 * falls back to the geofence and the manual "I'm home" button.
 */
class HomePresence(
    private val context: Context,
    private val homes: HomeRepository,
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

    /** The active home she is currently at, or null. */
    suspend fun matchedHome(): HomePlace? {
        val wifi = currentWifi() ?: return null
        return homes.matchesHomeWifi(wifi.ssid, wifi.bssid)
    }

    /**
     * "Take at home" is offered only when she is away. If home was never configured, or Wi-Fi
     * identity is unreadable, the button is hidden rather than offered misleadingly.
     */
    suspend fun isAwayFromHome(): Boolean {
        if (homes.activeHomes().isEmpty()) return false
        val wifi = currentWifi() ?: return false
        return homes.matchesHomeWifi(wifi.ssid, wifi.bssid) == null
    }
}

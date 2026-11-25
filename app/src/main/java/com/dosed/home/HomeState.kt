package com.dosed.home

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import com.dosed.DosedApp
import com.dosed.data.db.entities.PlaceEntity

/**
 * Where the phone is, read the only way this app reads it: which Wi-Fi network it is on.
 *
 * **There is no geofence.** A geofence monitors continuously so it can report a boundary crossing
 * at any instant, which means sampling GPS and scanning Wi-Fi around the clock, to answer a
 * question that matters for about half an hour a day. The app only cares at two moments, so it
 * only looks at two moments: when an alarm fires, and while a dose is held for home (SPEC.md
 * section 10).
 *
 * No coordinate is ever read or stored.
 */
class HomeState(private val app: DosedApp) {

    /** Four states, because each one has a different fix and they used to be one message. */
    sealed interface Wifi {
        /** One tap to the system's internet panel: the app cannot switch the radio on itself. */
        data object Off : Wifi

        /** Android will not name the network without location permission. */
        data object NeedsLocationPermission : Wifi

        data object NotConnected : Wifi

        data class Connected(val name: String?, val routerId: String?) : Wifi
    }

    fun wifi(): Wifi {
        val manager = app.getSystemService(WifiManager::class.java) ?: return Wifi.Off
        // Reading whether the radio is on needs only ACCESS_WIFI_STATE, which is granted on
        // install, so this works even when location permission is missing.
        if (!manager.isWifiEnabled) return Wifi.Off

        val connectivity = app.getSystemService(ConnectivityManager::class.java)
        val capabilities = connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
        if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true) {
            return Wifi.NotConnected
        }

        @Suppress("DEPRECATION")
        val info = manager.connectionInfo
        val routerId = info?.bssid?.takeIf { it.isNotBlank() && it != UNKNOWN_BSSID }
        val name = info?.ssid?.trim('"')?.takeIf { it.isNotBlank() && it != UNKNOWN_SSID }

        // Android hands back the unknown placeholders rather than refusing, so a missing
        // permission looks exactly like this.
        if (routerId == null && name == null) return Wifi.NeedsLocationPermission
        return Wifi.Connected(name, routerId)
    }

    suspend fun home(): PlaceEntity? = app.database.places().homeNow()

    /**
     * Matched by router ID, not by network name, so a neighbour's identically named network does
     * not count. With no home set, nothing is ever away: Take at home is simply not offered,
     * because an app should never offer a hold it cannot release.
     */
    suspend fun isAwayFromHome(): Boolean {
        val home = home() ?: return false
        val routerId = home.routerId ?: return false
        return when (val wifi = wifi()) {
            is Wifi.Connected -> !routerId.equals(wifi.routerId, ignoreCase = true)
            else -> true
        }
    }

    suspend fun isAtHome(): Boolean = home() != null && !isAwayFromHome()

    /** Any dose held for home, which is the only thing the service and the timed check exist for. */
    suspend fun anyoneWaiting(): Boolean = app.database.doseLog().waitingForHomeCount() > 0

    suspend fun startWatchingIfWaiting() {
        if (anyoneWaiting()) HomeMonitorService.start(app)
    }

    /**
     * Arrival is treated exactly like an active alarm: there is no "I'm home" confirmation to
     * tap, and the alarm resumes a configurable offset after rejoining (SPEC.md section 10).
     */
    suspend fun arrivedHome() {
        val log = app.database.doseLog()
        val offset = app.settings.current().homeOffsetMinutes
        val resumeAt = System.currentTimeMillis() + offset * 60_000L
        for (state in log.allAlarmState().filter { it.waitingForHome }) {
            log.putAlarmState(
                state.copy(
                    waitingForHome = false,
                    nextAlarmUtcMillis = minOf(resumeAt, state.missedCutoffUtcMillis),
                ),
            )
        }
        app.coordinator.tick()
    }

    private companion object {
        const val UNKNOWN_SSID = "<unknown ssid>"
        const val UNKNOWN_BSSID = "02:00:00:00:00:00"
    }
}

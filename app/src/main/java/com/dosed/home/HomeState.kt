package com.dosed.home

import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.Build
import com.dosed.DosedApp
import com.dosed.data.db.entities.PlaceEntity
import com.dosed.domain.HomeFingerprint

/**
 * Where the phone is, read the only way this app reads it: which Wi-Fi network it is on.
 *
 * **There is no geofence and there is no location permission.** A geofence monitors continuously
 * to report a boundary crossing at any instant, to answer a question that matters for about half
 * an hour a day. And the network's *name* is location data as far as Android is concerned, which
 * would cost fine location plus background location, for a medication reminder (SPEC.md section
 * 10).
 *
 * So the network is identified by what the connection already exposes to any app: the gateway,
 * the DHCP server, the DNS servers and the search domain. See [HomeFingerprint] for the trade
 * that makes.
 *
 * No coordinate is ever read or stored, and neither is the network's name.
 */
class HomeState(private val app: DosedApp) {

    /** Three states, because each one has a different fix and they used to be one message. */
    sealed interface Wifi {
        /** One tap to the system's internet panel: the app cannot switch the radio on itself. */
        data object Off : Wifi

        data object NotConnected : Wifi

        /** On a network, with enough of a reading to tell it from another one. */
        data class Connected(val fingerprint: HomeFingerprint) : Wifi
    }

    fun wifi(): Wifi {
        val manager = app.getSystemService(WifiManager::class.java)
        // Reading whether the radio is on needs only ACCESS_WIFI_STATE, which is granted on
        // install.
        if (manager != null && !manager.isWifiEnabled) return Wifi.Off

        val connectivity = app.getSystemService(ConnectivityManager::class.java)
            ?: return Wifi.NotConnected
        val network = connectivity.activeNetwork ?: return Wifi.NotConnected
        val capabilities = connectivity.getNetworkCapabilities(network)
        if (capabilities?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) != true) {
            return Wifi.NotConnected
        }

        val properties = connectivity.getLinkProperties(network) ?: return Wifi.NotConnected
        val fingerprint = fingerprintOf(properties)
        return if (fingerprint.isUsable) Wifi.Connected(fingerprint) else Wifi.NotConnected
    }

    /**
     * What the connection says about itself. Every field here is readable with
     * `ACCESS_NETWORK_STATE` alone, which is granted on install and is not a location permission.
     */
    private fun fingerprintOf(properties: LinkProperties): HomeFingerprint {
        val gateway = properties.routes
            .firstOrNull { it.isDefaultRoute }
            ?.gateway
            ?.hostAddress
        val dhcp = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            properties.dhcpServerAddress?.hostAddress
        } else {
            null
        }
        return HomeFingerprint(
            gateway = gateway,
            dhcpServer = dhcp,
            dnsServers = properties.dnsServers.mapNotNull { it.hostAddress }.sorted(),
            domain = properties.domains,
        )
    }

    suspend fun home(): PlaceEntity? = app.database.places().homeNow()

    /** The fingerprint on record for home, if one has been set. */
    suspend fun homeFingerprint(): HomeFingerprint? = HomeFingerprint.of(home()?.fingerprint)

    /**
     * With no home set, nothing is ever away: Take at home is simply not offered, because an app
     * should never offer a hold it cannot release.
     */
    suspend fun isAwayFromHome(): Boolean {
        val stored = homeFingerprint() ?: return false
        return when (val wifi = wifi()) {
            is Wifi.Connected -> !stored.matches(wifi.fingerprint)
            else -> true
        }
    }

    suspend fun isAtHome(): Boolean = homeFingerprint() != null && !isAwayFromHome()

    /** Any dose held for home, which is the only thing the service and the timed check exist for. */
    suspend fun anyoneWaiting(): Boolean = app.database.doseLog().waitingForHomeCount() > 0

    suspend fun startWatchingIfWaiting() {
        if (anyoneWaiting()) HomeMonitorService.start(app)
    }

    /** Set, or re-set while travelling. One home at a time, so this replaces the old one. */
    suspend fun setHome(label: String = "Home"): Boolean {
        val connected = wifi() as? Wifi.Connected ?: return false
        app.database.places().clear()
        app.database.places().put(
            PlaceEntity(label = label, fingerprint = connected.fingerprint.stored()),
        )
        return true
    }

    /**
     * The app was opened while a dose was being held for home.
     *
     * Opening it is a deliberate act by somebody who is holding the phone, so the hold ends and
     * the dose sounds now rather than after the arrival offset. **It does not close the dose.**
     * Holding for home is a delay with a condition instead of a timer, in the same family as
     * "remind me in fifteen minutes", so what ends is the waiting and nothing else
     * (user, 2026-12-04).
     */
    suspend fun openedTheApp() {
        val log = app.database.doseLog()
        val now = System.currentTimeMillis()
        for (state in log.allAlarmState().filter { it.waitingForHome }) {
            log.putAlarmState(
                state.copy(
                    waitingForHome = false,
                    nextAlarmUtcMillis = minOf(now, state.missedCutoffUtcMillis),
                ),
            )
        }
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
}

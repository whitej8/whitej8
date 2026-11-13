package com.pillcheck.home

import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.util.Log
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.pillcheck.PillCheckApp
import com.pillcheck.domain.DoseEvent
import com.pillcheck.domain.DoseStatus
import com.pillcheck.notify.Notifications
import kotlinx.coroutines.launch

/**
 * Runs only while a dose is held by "Take at home". Watches for her phone joining a home Wi-Fi
 * network, which is the fast signal (seconds after reconnect), and keeps the geofence backup
 * registered.
 *
 * It is a foreground service because a held dose has to survive Doze and aggressive battery
 * managers; it stops itself the moment nothing is waiting.
 */
class HomeMonitorService : LifecycleService() {

    private var callback: ConnectivityManager.NetworkCallback? = null

    override fun onCreate() {
        super.onCreate()
        val graph = PillCheckApp.graph(this)
        startForeground(
            Notifications.notificationId("home-monitor"),
            graph.notifications.homeMonitorNotification(),
        )
        registerWifiCallback()
        lifecycleScope.launch { runCatching { graph.tripHomes.syncFences() } }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        return START_STICKY
    }

    private fun registerWifiCallback() {
        val manager = getSystemService(ConnectivityManager::class.java) ?: return
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) = check()
            override fun onCapabilitiesChanged(
                network: Network,
                capabilities: NetworkCapabilities,
            ) = check()
        }
        callback = cb
        runCatching { manager.registerNetworkCallback(request, cb) }
            .onFailure { Log.w(TAG, "could not watch Wi-Fi", it) }
    }

    private fun check() {
        val graph = PillCheckApp.graph(this)
        lifecycleScope.launch {
            val wifi = graph.presence.currentWifi()
            if (wifi != null) {
                val home = graph.homes.matchesHomeWifi(wifi.ssid, wifi.bssid)
                if (home != null) {
                    graph.coordinator.onHomeArrival()
                    return@launch
                }
                // A network she has never been asked about, far from home: offer it as a trip
                // home, at most once a day.
                wifi.ssid?.let { graph.tripHomes.maybePromptForTrip(it) }
            }
        }
    }

    override fun onDestroy() {
        callback?.let { cb ->
            runCatching { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) }
        }
        callback = null
        super.onDestroy()
    }

    companion object {
        private const val TAG = "HomeMonitorService"

        fun start(context: Context) {
            val intent = Intent(context, HomeMonitorService::class.java)
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
            }.onFailure { Log.w(TAG, "could not start home monitor", it) }
        }

        fun stop(context: Context) {
            runCatching { context.stopService(Intent(context, HomeMonitorService::class.java)) }
        }

        /** Stop once nothing is waiting on arrival. */
        fun stopIfIdle(context: Context, openEvents: List<DoseEvent>) {
            if (openEvents.none { it.status == DoseStatus.WAITING_FOR_HOME }) stop(context)
        }
    }
}

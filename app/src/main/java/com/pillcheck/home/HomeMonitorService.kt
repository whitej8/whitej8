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
import com.pillcheck.domain.AlarmState
import com.pillcheck.notify.Notifications
import kotlinx.coroutines.launch

/**
 * Runs only while a dose is actually held by Take at home. Watches for their phone joining a home
 * or travel-home Wi-Fi network, which is the fast signal, and keeps the geofence backup
 * registered.
 *
 * It is a foreground service because a held dose has to survive Doze and an aggressive battery
 * manager; it stops itself the moment nothing is waiting.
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
        lifecycleScope.launch { runCatching { graph.travel.syncFences() } }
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
            runCatching {
                if (graph.presence.matchedPlace() != null) graph.coordinator.onHomeArrival()
            }.onFailure { Log.w(TAG, "arrival check failed", it) }
        }
    }

    override fun onDestroy() {
        callback?.let { cb ->
            runCatching {
                getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb)
            }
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

        fun stopIfIdle(context: Context, waiting: List<AlarmState>) {
            if (waiting.none { it.waitingForHome }) stop(context)
        }
    }
}

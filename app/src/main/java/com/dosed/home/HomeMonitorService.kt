package com.dosed.home

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.dosed.DosedApp
import com.dosed.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Watches for getting home, and **only while a dose is actually held for home**.
 *
 * It hosts the network callback, because an unhosted callback dies when the process is frozen,
 * and it stops itself the moment nothing is waiting. A foreground service running all day is a
 * different order of battery cost from one running for the half hour someone is out, and that
 * difference is the whole reason the geofence was removed (SPEC.md section 10).
 */
class HomeMonitorService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var timedCheck: Job? = null

    override fun onBind(intent: Intent?) = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIFICATION_ID, waitingNotification())
        watch()
        return START_STICKY
    }

    private fun watch() {
        val app = DosedApp.from(this)
        val connectivity = getSystemService(ConnectivityManager::class.java)

        // The fast path, and it costs nothing: the radio is already on and nothing scans.
        callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                scope.launch { check(app) }
            }
        }.also {
            connectivity?.registerNetworkCallback(
                NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .build(),
                it,
            )
        }

        // The backstop, for a callback that was missed or never registered. It cancels itself the
        // first time it finds nothing waiting.
        timedCheck = scope.launch {
            while (true) {
                val minutes = app.settings.current().homeCheckMinutes
                delay(minutes * 60_000L)
                if (!check(app)) return@launch
            }
        }
    }

    /** Returns whether anything is still waiting; false stops the service. */
    private suspend fun check(app: DosedApp): Boolean {
        if (!app.home.anyoneWaiting()) {
            stopSelf()
            return false
        }
        when (app.home.wifi()) {
            HomeState.Wifi.Off -> postWifiOff(app)
            else -> cancelWifiOff()
        }
        if (app.home.isAtHome()) {
            app.home.arrivedHome()
            if (!app.home.anyoneWaiting()) {
                stopSelf()
                return false
            }
        }
        return true
    }

    /**
     * The app cannot switch the radio on: `setWifiEnabled` has done nothing for third-party apps
     * since Android 10. What it can do is say so and put the system's own internet panel one tap
     * away, so nobody goes hunting through Settings and then has to find their way back.
     */
    private suspend fun postWifiOff(app: DosedApp) {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(QUIET_CHANNEL) == null) {
            manager.createNotificationChannel(
                NotificationChannel(QUIET_CHANNEL, "Home", NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val panel = PendingIntent.getActivity(
            this,
            0,
            Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(this, QUIET_CHANNEL)
            .setSmallIcon(R.drawable.ic_pill)
            .setContentTitle("Wi-Fi is off.")
            .setContentText("I can't tell when you get home, so the dose will not sound on arrival.")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "I can't tell when you get home, so the dose will not sound on arrival.",
                ),
            )
            // Posted under one id with only-alert-once, so the timed check can keep calling this
            // without it sounding more than once.
            .setOnlyAlertOnce(true)
            .setContentIntent(panel)
            .setAutoCancel(true)
            .build()
        // Checked rather than caught, the same way the dose alarm does it: without the
        // permission this cannot post, and that must not take the service down.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        runCatching { NotificationManagerCompat.from(this).notify(WIFI_OFF_ID, notification) }
    }

    private fun cancelWifiOff() {
        NotificationManagerCompat.from(this).cancel(WIFI_OFF_ID)
    }

    private fun waitingNotification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        if (manager?.getNotificationChannel(QUIET_CHANNEL) == null) {
            manager?.createNotificationChannel(
                NotificationChannel(QUIET_CHANNEL, "Home", NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        return NotificationCompat.Builder(this, QUIET_CHANNEL)
            .setSmallIcon(R.drawable.ic_pill)
            .setContentTitle("Waiting until you are home")
            .setContentText("The dose will sound when you get in.")
            .setOngoing(true)
            .build()
    }

    override fun onDestroy() {
        callback?.let { getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(it) }
        timedCheck?.cancel()
        cancelWifiOff()
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        private const val NOTIFICATION_ID = 2001
        private const val WIFI_OFF_ID = 2002
        private const val QUIET_CHANNEL = "home"

        fun start(context: Context) {
            runCatching {
                context.startForegroundService(Intent(context, HomeMonitorService::class.java))
            }
        }
    }
}

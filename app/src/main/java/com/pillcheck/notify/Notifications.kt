package com.pillcheck.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.pillcheck.MainActivity
import com.pillcheck.R
import com.pillcheck.alarm.FullScreenAlarmActivity
import com.pillcheck.alarm.NotificationActionReceiver
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/**
 * All user-visible alerting. Three channels:
 *
 *  - reminder: her dose reminder. Ongoing, high importance, re-sounds every alert delay.
 *  - alerts:   his late alerts. High importance.
 *  - status:   quiet notices (pairing, schedule changes, home monitoring).
 *
 * Android 14 lets the user swipe an ongoing notification away, so the reminder carries a
 * deleteIntent that re-posts it at once. Only a pill photo actually clears it.
 */
class Notifications(private val context: Context) {

    private val manager = NotificationManagerCompat.from(context)

    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val reminder = NotificationChannel(
            CHANNEL_REMINDER,
            context.getString(R.string.channel_reminder_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_reminder_desc)
            enableVibration(true)
            setBypassDnd(false) // the phone's owner decides; we do not force it
        }
        val alerts = NotificationChannel(
            CHANNEL_ALERTS,
            context.getString(R.string.channel_alerts_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_alerts_desc)
            enableVibration(true)
        }
        val status = NotificationChannel(
            CHANNEL_STATUS,
            context.getString(R.string.channel_status_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply { description = context.getString(R.string.channel_status_desc) }

        manager.createNotificationChannels(listOf(reminder, alerts, status))
    }

    val canPost: Boolean
        get() = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * The dose reminder. [awayFromHome] decides whether "Take at home" is offered, per spec:
     * it is shown only when she is away.
     */
    fun showDoseReminder(
        eventId: String,
        slotLabel: String,
        pillCount: Int,
        scheduledAt: Instant,
        awayFromHome: Boolean,
        fullScreen: Boolean,
        /** True during a Delay window: still on screen, but quiet until it sounds again. */
        silent: Boolean = false,
        zone: ZoneId = ZoneId.systemDefault(),
    ) {
        val time = TIME_FORMAT.format(scheduledAt.atZone(zone))
        val title = if (pillCount > 0) "Take pills: $pillCount pills" else "Take pills"
        val body = buildString {
            append("$time dose")
            if (slotLabel.isNotBlank()) append(" · $slotLabel")
        }

        val builder = baseReminder(eventId)
            .setContentTitle(title)
            .setContentText(body)
            .setSubText(context.getString(R.string.limit_note))
            .setSilent(silent)
            .addAction(
                0,
                context.getString(R.string.action_take_now),
                actionIntent(NotificationActionReceiver.ACTION_TAKE_NOW, eventId),
            )
            .addAction(
                0,
                context.getString(R.string.action_delay),
                actionIntent(NotificationActionReceiver.ACTION_DELAY, eventId),
            )

        if (awayFromHome) {
            builder.addAction(
                0,
                context.getString(R.string.action_take_at_home),
                actionIntent(NotificationActionReceiver.ACTION_TAKE_AT_HOME, eventId),
            )
        }

        if (fullScreen) {
            builder.setFullScreenIntent(fullScreenIntent(eventId, title, body), true)
        }

        post(notificationId(eventId), builder.build())
    }

    /** Held by "Take at home": no sound until she arrives, but still visibly open. */
    fun showWaitingForHome(
        eventId: String,
        slotLabel: String,
        dueBy: Instant,
        zone: ZoneId = ZoneId.systemDefault(),
    ) {
        val builder = baseReminder(eventId)
            .setContentTitle("Waiting until home")
            .setContentText("$slotLabel dose due by ${TIME_FORMAT.format(dueBy.atZone(zone))}")
            .setSilent(true)
            .addAction(
                0,
                context.getString(R.string.action_im_home),
                actionIntent(NotificationActionReceiver.ACTION_IM_HOME, eventId),
            )
            .addAction(
                0,
                context.getString(R.string.action_take_now),
                actionIntent(NotificationActionReceiver.ACTION_TAKE_NOW, eventId),
            )
        post(notificationId(eventId), builder.build())
    }

    fun cancelDoseReminder(eventId: String) = manager.cancel(notificationId(eventId))

    // ---------------------------------------------------------------- watcher phone

    /** "9:00 AM pills not taken, 30 min late". Driven by his own timer, not by her phone. */
    fun showLateAlert(
        eventId: String,
        slotLabel: String,
        scheduledAt: Instant,
        late: Duration,
        noConfirmationReceived: Boolean,
        zone: ZoneId = ZoneId.systemDefault(),
    ) {
        val time = TIME_FORMAT.format(scheduledAt.atZone(zone))
        val text = if (noConfirmationReceived) {
            "No confirmation received"
        } else {
            "${late.toMinutes()} min late"
        }
        val builder = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_pill)
            .setContentTitle("$time pills not taken")
            .setContentText(text)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setContentIntent(openApp(eventId))
        if (slotLabel.isNotBlank()) builder.setSubText(slotLabel)
        post(notificationId("late-$eventId"), builder.build())
    }

    /** "Taken late, 9:47 AM" once the dose finally clears. */
    fun showFollowUp(
        eventId: String,
        title: String,
        text: String,
    ) {
        val builder = NotificationCompat.Builder(context, CHANNEL_ALERTS)
            .setSmallIcon(R.drawable.ic_pill)
            .setContentTitle(title)
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openApp(eventId))
        post(notificationId("followup-$eventId"), builder.build())
    }

    fun cancelLateAlert(eventId: String) = manager.cancel(notificationId("late-$eventId"))

    /**
     * "Staying here? Use as home until Sunday." One tap saves the Wi-Fi name and a pin; at most
     * one of these per day.
     */
    fun showTripPrompt(ssid: String, until: Instant, zone: ZoneId = ZoneId.systemDefault()) {
        val untilLabel = DAY_FORMAT.format(until.atZone(zone))
        val builder = NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_pill)
            .setContentTitle("Staying here?")
            .setContentText("Use \"$ssid\" as home until $untilLabel")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setAutoCancel(true)
            .setContentIntent(openApp("trip-$ssid"))
            .addAction(
                0,
                "Use as home",
                tripIntent(NotificationActionReceiver.ACTION_SET_TRIP_HOME, ssid),
            )
            .addAction(
                0,
                "Not now",
                tripIntent(NotificationActionReceiver.ACTION_DISMISS_TRIP, ssid),
            )
        post(notificationId("trip-$ssid"), builder.build())
    }

    fun showStatus(key: String, title: String, text: String) {
        val builder = NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_pill)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setAutoCancel(true)
            .setContentIntent(openApp(key))
        post(notificationId("status-$key"), builder.build())
    }

    /** Foreground notification for the home monitor service. */
    fun homeMonitorNotification(): Notification =
        NotificationCompat.Builder(context, CHANNEL_STATUS)
            .setSmallIcon(R.drawable.ic_pill)
            .setContentTitle("Waiting for you to get home")
            .setContentText("A dose is held until you arrive.")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openApp("home-monitor"))
            .build()

    // ---------------------------------------------------------------- plumbing

    private fun baseReminder(eventId: String) =
        NotificationCompat.Builder(context, CHANNEL_REMINDER)
            .setSmallIcon(R.drawable.ic_pill)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(false)
            .setContentIntent(openApp(eventId))
            // Android 14+ allows swiping an ongoing notification away. Re-post immediately:
            // only a pill photo clears this.
            .setDeleteIntent(
                actionIntent(NotificationActionReceiver.ACTION_REPOST, eventId),
            )

    private fun actionIntent(action: String, eventId: String): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            this.action = action
            putExtra(NotificationActionReceiver.EXTRA_EVENT_ID, eventId)
        }
        return PendingIntent.getBroadcast(
            context,
            notificationId("$action|$eventId"),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun tripIntent(action: String, ssid: String): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            this.action = action
            putExtra(NotificationActionReceiver.EXTRA_WIFI_SSID, ssid)
        }
        return PendingIntent.getBroadcast(
            context,
            notificationId("$action|$ssid"),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun openApp(key: String): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            context,
            notificationId("open|$key"),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun fullScreenIntent(eventId: String, title: String, body: String): PendingIntent {
        val intent = Intent(context, FullScreenAlarmActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK
            putExtra(FullScreenAlarmActivity.EXTRA_EVENT_ID, eventId)
            putExtra(FullScreenAlarmActivity.EXTRA_TITLE, title)
            putExtra(FullScreenAlarmActivity.EXTRA_BODY, body)
        }
        return PendingIntent.getActivity(
            context,
            notificationId("fullscreen|$eventId"),
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun post(id: Int, notification: Notification) {
        if (!canPost) return
        runCatching { manager.notify(id, notification) }
    }

    companion object {
        const val CHANNEL_REMINDER = "pillcheck_reminder"
        const val CHANNEL_ALERTS = "pillcheck_alerts"
        const val CHANNEL_STATUS = "pillcheck_status"

        private val TIME_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")
        private val DAY_FORMAT: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE")

        /** Stable, collision-resistant enough for a two-person app. */
        fun notificationId(key: String): Int = abs(key.hashCode()).let { if (it == 0) 1 else it }
    }
}

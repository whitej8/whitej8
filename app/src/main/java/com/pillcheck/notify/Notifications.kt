package com.pillcheck.notify

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.media.AudioAttributes
import android.net.Uri
import android.provider.Settings
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.pillcheck.MainActivity
import com.pillcheck.R
import com.pillcheck.alarm.FullScreenAlarmActivity
import com.pillcheck.alarm.NotificationActionReceiver
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlin.math.abs

/**
 * Two channels: the dose alarm, and the quieter pop-ups (pharmacy refill, organizer fill,
 * updates, home monitoring).
 *
 * The dose alarm is an ongoing high-priority notification with no dismiss action. Android 14
 * lets an ongoing notification be swiped away, so it carries a `deleteIntent` that re-posts it
 * at once -- a matching photo is the only thing that clears it.
 */
class Notifications(private val context: Context) {

    private val manager = NotificationManagerCompat.from(context)

    /**
     * Which alarm channel the next dose alarm is posted to.
     *
     * A channel's sound is fixed once Android has seen the channel, so choosing a different
     * sound means a differently named channel. Until [ensureChannels] has been told which one
     * that is, the base channel is used: worst case the phone plays its own alarm sound, which
     * is far better than posting to a channel that does not exist and sounding nothing at all.
     */
    @Volatile
    private var alarmChannelId: String = CHANNEL_ALARM

    /**
     * @param alarmSoundUri the chosen alarm sound, or blank for the phone's own
     * @param serial [com.pillcheck.domain.AppSettings.alarmChannelSerial]
     */
    fun ensureChannels(alarmSoundUri: String = "", serial: Int = 0) {
        val id = if (serial <= 0) CHANNEL_ALARM else "${CHANNEL_ALARM}_$serial"
        val sound = alarmSoundUri.takeIf { it.isNotBlank() }
            ?.let { runCatching { Uri.parse(it) }.getOrNull() }
            ?: Settings.System.DEFAULT_ALARM_ALERT_URI

        val alarm = NotificationChannel(
            id,
            context.getString(R.string.channel_alarm_name),
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = context.getString(R.string.channel_alarm_desc)
            enableVibration(true)
            // A dose alarm has to sound through Do Not Disturb: a dose missed because the
            // phone was on silent overnight is the failure this app exists to prevent. The
            // request is only honoured once Do Not Disturb access has been granted, which is
            // asked for during setup; without it this line is quietly ignored.
            setBypassDnd(true)
            // Alarm stream rather than notification stream, so it follows the alarm volume and
            // not the one people turn down.
            setSound(
                sound,
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ALARM)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build(),
            )
        }
        val reminders = NotificationChannel(
            CHANNEL_REMINDERS,
            context.getString(R.string.channel_reminders_name),
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply { description = context.getString(R.string.channel_reminders_desc) }

        manager.createNotificationChannels(listOf(alarm, reminders))
        alarmChannelId = id

        // Old serials are left behind rather than deleted, because deleting a channel keeps
        // its settings on file and hands them back if the id is ever reused. They are invisible
        // once nothing posts to them.
    }

    val canPost: Boolean
        get() = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * "9:00 AM: take 4 pills", with Take now / Delay / Take at home. Take at home appears only
     * when they are away, because offering it at home would be a button that does nothing.
     */
    fun showDoseAlarm(
        eventId: String,
        doseName: String,
        pillCount: Int,
        scheduledAt: Instant,
        awayFromHome: Boolean,
        fullScreen: Boolean,
        silent: Boolean = false,
        zone: ZoneId = ZoneId.systemDefault(),
    ) {
        val time = TIME.format(scheduledAt.atZone(zone))
        val title = if (pillCount > 0) "$time: take $pillCount pills" else "$time: take your dose"
        val body = context.getString(R.string.alarm_body)

        val builder = baseAlarm(eventId)
            .setContentTitle(title)
            .setContentText(body)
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

    /** Held by Take at home: visible and open, but quiet until they arrive. */
    fun showWaitingForHome(
        eventId: String,
        doseName: String,
        dueBy: Instant,
        zone: ZoneId = ZoneId.systemDefault(),
    ) {
        val builder = baseAlarm(eventId)
            .setContentTitle("Waiting until you're home")
            .setContentText("$doseName due by ${TIME.format(dueBy.atZone(zone))}")
            .setSilent(true)
            // No "I'm home" button. Confirming something the phone can already tell is a
            // question for the sake of asking, and the dose comes back by itself a few minutes
            // after the Wi-Fi says the phone is back. "Take now" stays for getting on with it.
            .addAction(
                0,
                context.getString(R.string.action_take_now),
                actionIntent(NotificationActionReceiver.ACTION_TAKE_NOW, eventId),
            )
        post(notificationId(eventId), builder.build())
    }

    fun cancelDoseAlarm(eventId: String) = manager.cancel(notificationId(eventId))

    /** "Time for a pharmacy refill: Med A (7 days left)", one Dismiss button. */
    fun showPharmacyRefill(medicine: String, daysLeft: Int) {
        val builder = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_pill)
            .setContentTitle("Time for a pharmacy refill")
            .setContentText("$medicine ($daysLeft days left)")
            .setAutoCancel(true)
            .setContentIntent(openApp("refill-$medicine"))
            .addAction(0, context.getString(R.string.action_dismiss), dismissIntent("refill-$medicine"))
        post(notificationId("refill-$medicine"), builder.build())
    }

    /** "Time to refill your pill organizer", with Fill now and Dismiss. */
    fun showFillReminder(earlyNotice: Boolean) {
        val builder = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_pill)
            .setContentTitle("Time to refill your pill organizer")
            .setContentText(
                if (earlyNotice) "Coming up soon." else "It needs filling before the next dose.",
            )
            .setAutoCancel(true)
            .setContentIntent(MainActivity.fillPendingIntent(context))
            .addAction(0, context.getString(R.string.action_fill_now), MainActivity.fillPendingIntent(context))
            .addAction(0, context.getString(R.string.action_dismiss), dismissIntent(FILL_KEY))
        post(notificationId(FILL_KEY), builder.build())
    }

    fun showUpdateAvailable(versionName: String) {
        val builder = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_pill)
            .setContentTitle("Dosed $versionName is available")
            .setContentText("Open Settings to install it.")
            .setAutoCancel(true)
            .setContentIntent(openApp("update"))
        post(notificationId("update"), builder.build())
    }

    fun showNotice(key: String, title: String, text: String) {
        val builder = NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_pill)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setAutoCancel(true)
            .setContentIntent(openApp(key))
        post(notificationId(key), builder.build())
    }

    fun cancel(key: String) = manager.cancel(notificationId(key))

    /** Foreground notification for the home monitor, which only runs while a dose is held. */
    fun homeMonitorNotification(): Notification =
        NotificationCompat.Builder(context, CHANNEL_REMINDERS)
            .setSmallIcon(R.drawable.ic_pill)
            .setContentTitle("Waiting for you to get home")
            .setContentText("A dose is held until you arrive.")
            .setOngoing(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setContentIntent(openApp("home-monitor"))
            .build()

    // ---------------------------------------------------------------- plumbing

    private fun baseAlarm(eventId: String) =
        NotificationCompat.Builder(context, alarmChannelId)
            .setSmallIcon(R.drawable.ic_pill)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(false)
            .setContentIntent(MainActivity.capturePendingIntent(context, eventId))
            .setDeleteIntent(actionIntent(NotificationActionReceiver.ACTION_REPOST, eventId))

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

    private fun dismissIntent(key: String): PendingIntent {
        val intent = Intent(context, NotificationActionReceiver::class.java).apply {
            action = NotificationActionReceiver.ACTION_DISMISS
            putExtra(NotificationActionReceiver.EXTRA_KEY, key)
        }
        return PendingIntent.getBroadcast(
            context,
            notificationId("dismiss|$key"),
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
        const val CHANNEL_ALARM = "pillcheck_alarm"
        const val CHANNEL_REMINDERS = "pillcheck_reminders"
        const val FILL_KEY = "organizer-fill"

        private val TIME: DateTimeFormatter = DateTimeFormatter.ofPattern("h:mm a")

        fun notificationId(key: String): Int = abs(key.hashCode()).let { if (it == 0) 1 else it }
    }
}

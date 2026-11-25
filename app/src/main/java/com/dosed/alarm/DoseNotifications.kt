package com.dosed.alarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.net.Uri
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.dosed.MainActivity
import com.dosed.R

/**
 * The dose alarm, as a notification.
 *
 * It is ongoing and has no dismiss action. On Android 14 and above a user can swipe an ongoing
 * notification away, so its delete intent re-posts it at once: the alarm stops when the dose is
 * dealt with, and not before (SPEC.md section 3).
 *
 * Do Not Disturb is overridden and it plays at alarm volume. A silent dose alarm is the failure
 * the app exists to prevent, so silent is deliberately not an option.
 */
class DoseNotifications(private val context: Context) {

    fun ensureChannel(soundUri: String?) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val id = channelId(soundUri)
        if (manager.getNotificationChannel(id) != null) return

        // Android ignores a sound change on an existing channel, so changing it builds a new one
        // under a new id and the old channel is removed.
        manager.notificationChannels
            .filter { it.id.startsWith(ALARM_CHANNEL_PREFIX) && it.id != id }
            .forEach { manager.deleteNotificationChannel(it.id) }

        val channel = NotificationChannel(id, "Dose alarm", NotificationManager.IMPORTANCE_HIGH)
        channel.description = "Sounds at each dose time, and again until the dose is dealt with."
        channel.setBypassDnd(true)
        channel.enableVibration(true)
        channel.setSound(
            soundUri?.let(Uri::parse) ?: android.provider.Settings.System.DEFAULT_ALARM_ALERT_URI,
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        manager.createNotificationChannel(channel)
    }

    /**
     * [awayFromHome] decides whether Take at home is offered at all: never offer a hold that
     * cannot be released (SPEC.md section 10).
     */
    fun postDose(
        eventId: Long,
        title: String,
        contents: String,
        soundUri: String?,
        awayFromHome: Boolean,
        fullScreen: Boolean,
    ) {
        ensureChannel(soundUri)

        val open = PendingIntent.getActivity(
            context,
            eventId.toInt(),
            Intent(context, MainActivity::class.java)
                .setAction(Intent.ACTION_VIEW)
                .putExtra(MainActivity.EXTRA_DOSE_EVENT_ID, eventId)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

        val builder = NotificationCompat.Builder(context, channelId(soundUri))
            .setSmallIcon(R.drawable.ic_pill)
            .setContentTitle(title)
            .setContentText(contents)
            .setStyle(NotificationCompat.BigTextStyle().bigText(contents))
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(false)
            .setContentIntent(open)
            // Swiping it away on Android 14 and above puts it straight back.
            .setDeleteIntent(action(eventId, NotificationActionReceiver.ACTION_REPOST))
            // Take now is the primary action, and it is what tapping the body does.
            .addAction(0, "Take now", open)
            .addAction(0, "Delay", action(eventId, NotificationActionReceiver.ACTION_DELAY))

        if (awayFromHome) {
            builder.addAction(0, "At home", action(eventId, NotificationActionReceiver.ACTION_AT_HOME))
        }
        if (fullScreen) {
            builder.setFullScreenIntent(open, true)
        }

        notify(doseNotificationId(eventId), builder.build())
    }

    fun cancelDose(eventId: Long) {
        NotificationManagerCompat.from(context).cancel(doseNotificationId(eventId))
    }

    private fun notify(id: Int, notification: Notification) {
        // Posting without the permission throws on Android 13 and above; the audit at launch is
        // what makes sure it was asked for, and a missing permission must not take the app down.
        runCatching { NotificationManagerCompat.from(context).notify(id, notification) }
    }

    private fun action(eventId: Long, action: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        (eventId.toInt() * 31) + action.hashCode(),
        Intent(context, NotificationActionReceiver::class.java)
            .setAction(action)
            .putExtra(NotificationActionReceiver.EXTRA_EVENT_ID, eventId),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun channelId(soundUri: String?): String =
        ALARM_CHANNEL_PREFIX + (soundUri?.hashCode()?.toString() ?: "default")

    companion object {
        private const val ALARM_CHANNEL_PREFIX = "dose-alarm-"

        fun doseNotificationId(eventId: Long): Int = 1000 + eventId.toInt()
    }
}

package com.pillcheck.ui.common

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.ContextCompat

/**
 * What is currently granted, and what each missing one costs.
 *
 * Every permission this app needs can be revoked after setup, and almost all of them fail
 * *silently*: notifications off means no alarm ever appears, SMS off means the texts queue and
 * expire with nobody told, install-unknown-apps off means the updater dies at the last step.
 * Silence is the one failure mode a medication reminder must not have, so the state is checked
 * where it matters rather than assumed from setup.
 */
object PermissionWatch {

    /** A missing permission, phrased by what breaks rather than by its name. */
    data class Gap(
        val title: String,
        val consequence: String,
        val actionLabel: String,
        /** Opens whatever grants it: a runtime prompt is handled by the caller instead. */
        val settingsIntent: Intent?,
        val kind: Kind,
    )

    enum class Kind { NOTIFICATIONS, SMS, EXACT_ALARMS, FULL_SCREEN, INSTALL_PACKAGES, DND }

    fun notificationsGranted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    fun smsGranted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED

    fun cameraGranted(context: Context): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * Android 8 and up will not let an app install an APK until the user allows it to, so the
     * in-app updater cannot work without this.
     */
    fun canInstallPackages(context: Context): Boolean =
        context.packageManager.canRequestPackageInstalls()

    /**
     * Android 14 took the full-screen intent away from apps that are not a clock or a phone
     * dialler; it has to be granted by hand.
     */
    fun canUseFullScreenIntent(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) return true
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.canUseFullScreenIntent()
    }

    /**
     * Whether the dose alarm may sound through Do Not Disturb.
     *
     * The channel asks to bypass it, but the request is ignored until this is granted, and the
     * failure is silent: the alarm simply does not make a noise at the hour it matters most.
     */
    fun canBypassDoNotDisturb(context: Context): Boolean {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return false
        return manager.isNotificationPolicyAccessGranted
    }

    fun doNotDisturbSettings(): Intent =
        Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS)

    fun appSettings(context: Context): Intent = Intent(
        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
        Uri.fromParts("package", context.packageName, null),
    )

    fun installSources(context: Context): Intent = Intent(
        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        Uri.parse("package:${context.packageName}"),
    )

    fun fullScreenIntentSettings(context: Context): Intent? =
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            null
        } else {
            Intent(
                Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT,
                Uri.parse("package:${context.packageName}"),
            )
        }

    /**
     * The gaps worth interrupting them for, worst first.
     *
     * @param hasRecipients whether anyone is on the SMS list; without one, SMS being off costs
     *   nothing and saying so would be noise
     * @param exactAlarms from the alarm scheduler, which knows whether the grant still holds
     */
    fun gaps(
        context: Context,
        hasRecipients: Boolean,
        exactAlarms: Boolean,
        fullScreenAlarmWanted: Boolean,
    ): List<Gap> {
        val gaps = mutableListOf<Gap>()

        if (!notificationsGranted(context)) {
            gaps += Gap(
                title = "Notifications are off",
                consequence = "No dose alarm will appear at all. Nothing else in the app works " +
                    "without this.",
                actionLabel = "Turn on notifications",
                settingsIntent = appSettings(context),
                kind = Kind.NOTIFICATIONS,
            )
        }

        if (hasRecipients && !smsGranted(context)) {
            gaps += Gap(
                title = "Texts are off",
                consequence = "Nobody on the SMS list will be told about a late, missed or " +
                    "partial dose. The texts queue up and are never sent.",
                actionLabel = "Allow texts",
                settingsIntent = null, // a runtime prompt can still be shown
                kind = Kind.SMS,
            )
        }

        if (!exactAlarms) {
            gaps += Gap(
                title = "Exact alarms are off",
                consequence = "The alarm and the late text will drift by minutes or hours " +
                    "instead of landing on the dose time.",
                actionLabel = "Open alarm settings",
                settingsIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                } else {
                    null
                },
                kind = Kind.EXACT_ALARMS,
            )
        }

        if (!canBypassDoNotDisturb(context)) {
            gaps += Gap(
                title = "Do Not Disturb will silence the alarm",
                consequence = "The dose alarm will not sound while the phone is on Do Not " +
                    "Disturb, which is usually overnight.",
                actionLabel = "Allow through Do Not Disturb",
                settingsIntent = doNotDisturbSettings(),
                kind = Kind.DND,
            )
        }

        if (fullScreenAlarmWanted && !canUseFullScreenIntent(context)) {
            gaps += Gap(
                title = "Full-screen alarm is blocked",
                consequence = "The dose alarm will not take over the lock screen; it will only " +
                    "appear as a notification.",
                actionLabel = "Allow full-screen alarm",
                settingsIntent = fullScreenIntentSettings(context),
                kind = Kind.FULL_SCREEN,
            )
        }

        return gaps
    }
}

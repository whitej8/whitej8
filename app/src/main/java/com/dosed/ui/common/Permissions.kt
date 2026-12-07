package com.dosed.ui.common

import android.Manifest
import android.app.Activity
import android.app.AlarmManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.dosed.DosedApp
import com.dosed.alarm.canUseFullScreen

/**
 * What is switched off, and the switch.
 *
 * A banner that reports a broken permission without granting it is worse than no banner: it tells
 * somebody their app does not work and leaves them there. So every one of these carries the fix,
 * and when Android has stopped asking (two refusals, after which the dialog never appears again)
 * the fix becomes the app's own page in Settings, which always works.
 *
 * The one it exists for is SEND_SMS. In the previous build it was never requested, so the texts
 * failed, the outbox gave up, and a missed dose produced silence that read exactly like a dose
 * taken on time (SPEC.md section 17).
 */
/**
 * The one button on the first screen: every runtime permission the app needs, in one run of
 * system dialogs, and the way off that screen once they are there.
 *
 * The permissions are not optional extras. Without the camera there is no check, and without
 * texts a missed dose is silence (SPEC.md section 17), so somebody who refuses them does not
 * want this app (user, 2026-12-04). That is why there is one button and no report: it asks, and
 * it asks again on every tap rather than turning into a list of faults. The dialogs are not
 * opened for them either, because a tap is what says the screen has been read.
 *
 * When Android has stopped asking, which it does after two refusals, the dialog would no longer
 * appear at all, so the button becomes the app's own page in Settings, which always works.
 *
 * @param onGranted the next step, taken as soon as nothing is missing.
 */
@Composable
fun GrantPermissions(
    onGranted: () -> Unit,
    /** What the button says while it can still ask. "Open Settings" always wins once it cannot. */
    askLabel: String = "Grant Permissions",
    /** How the button is drawn. The label it is handed is the one it must show. */
    button: @Composable (label: String, onClick: () -> Unit) -> Unit = { label, click ->
        PrimaryButton(label, onClick = click)
    },
) {
    val context = LocalContext.current
    val activity = context as? Activity
    val latest by rememberUpdatedState(onGranted)

    // Re-read after every answer. Which ones have been asked for in this run outlives that
    // re-read, because that is what tells a first refusal from Android having stopped asking.
    var round by remember { mutableStateOf(0) }
    val alreadyAsked = remember { mutableStateListOf<String>() }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) {
        round++
        // Granted, so there is nothing left to say here: on to the medicines.
        if (missingPermissions(context).isEmpty()) latest()
    }

    val missing = remember(round) { missingPermissions(context) }
    val askingWorks = activity == null || missing.any { want ->
        want.permission !in alreadyAsked ||
            ActivityCompat.shouldShowRequestPermissionRationale(activity, want.permission)
    }

    val label = when {
        missing.isEmpty() -> askLabel
        askingWorks -> askLabel
        // Android has stopped asking, after two refusals, so the dialog would no longer appear
        // and the only route left is the app's own page in Settings. The button has to say so,
        // whatever the caller wanted it to read: a button that still says "Get DOSED" and opens
        // a settings page instead of asking is a button that lies about what it does.
        else -> "Open Settings"
    }

    button(label) {
        when {
            missing.isEmpty() -> latest()
            askingWorks -> {
                missing.forEach { if (it.permission !in alreadyAsked) alreadyAsked.add(it.permission) }
                launcher.launch(wantedPermissions().toTypedArray())
            }
            else -> context.openAppSettings()
        }
    }
}

/**
 * The system camera, with the permission asked for first.
 *
 * `ACTION_IMAGE_CAPTURE` from an app that declares CAMERA is refused with a SecurityException
 * unless the app holds the grant, and that throw kills the process rather than coming back as a
 * cancelled capture. Three screens launched it without asking, and all three crashed on a phone
 * that had not been through the dose camera (crash, 2026-12-03).
 */
class CameraCapture internal constructor(
    private val context: Context,
    private val take: (Uri) -> Unit,
    private val ask: () -> Unit,
    private val pending: androidx.compose.runtime.MutableState<Uri?>,
    private val refusedState: androidx.compose.runtime.MutableState<Boolean>,
) {
    /** True once the camera has been refused, so a screen can say so instead of going quiet. */
    val refused: Boolean get() = refusedState.value

    fun launch(target: Uri) {
        refusedState.value = false
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            take(target)
        } else {
            pending.value = target
            ask()
        }
    }
}

/**
 * The camera permission on its own, for a screen that opens the camera itself rather than handing
 * the job to `ACTION_IMAGE_CAPTURE`.
 *
 * [rememberCameraCapture] asks and then launches an intent. This asks and then says whether it
 * may proceed, which is what a CameraX preview needs.
 */
class CameraGrant internal constructor(
    private val context: Context,
    private val ask: () -> Unit,
    private val refusedState: androidx.compose.runtime.MutableState<Boolean>,
) {
    val granted: Boolean
        get() = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED

    /** True once it has been refused, so a screen can say so instead of showing black. */
    val refused: Boolean get() = refusedState.value

    fun request() {
        refusedState.value = false
        ask()
    }
}

@Composable
fun rememberCameraGrant(onGranted: () -> Unit = {}): CameraGrant {
    val context = LocalContext.current
    val refused = remember { mutableStateOf(false) }
    val latest by rememberUpdatedState(onGranted)
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted) latest() else refused.value = true
    }
    return remember {
        CameraGrant(context, { launcher.launch(Manifest.permission.CAMERA) }, refused)
    }
}

@Composable
fun rememberCameraCapture(onResult: (Boolean) -> Unit): CameraCapture {
    val context = LocalContext.current
    val pending = remember { mutableStateOf<Uri?>(null) }
    val refused = remember { mutableStateOf(false) }
    // The walkthrough's callback is about the step it is on, and the step changes under it. The
    // launchers keep their own callback current; this is for the paths that do not go through
    // one, so a failure never reports against the medicine before last.
    val latest by rememberUpdatedState(onResult)

    val takePicture = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { taken -> onResult(taken) }

    // Belt and braces: a SecurityException here is a crash, and the check above can still be
    // out of date if the grant is revoked while the screen is open.
    val take: (Uri) -> Unit = { target ->
        runCatching { takePicture.launch(target) }.onFailure {
            refused.value = true
            latest(false)
        }
    }

    val askCamera = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        val target = pending.value
        pending.value = null
        if (granted && target != null) {
            take(target)
        } else {
            refused.value = true
            latest(false)
        }
    }

    return remember {
        CameraCapture(
            context = context,
            take = take,
            ask = { askCamera.launch(Manifest.permission.CAMERA) },
            pending = pending,
            refusedState = refused,
        )
    }
}

/** Shown where a photograph was wanted and the camera is not allowed. */
@Composable
fun CameraRefusedBanner() {
    val context = LocalContext.current
    Banner(
        kind = BannerKind.Danger,
        text = "I can't use the camera.",
        detail = "Every photograph in the app needs it, including the check that tells your " +
            "pills apart.",
        actionLabel = "Settings",
        onAction = { context.openAppSettings() },
    )
}

@Composable
fun PermissionBanners() {
    val context = LocalContext.current
    val activity = context as? Activity

    // Re-read after every answer, so a granted permission's banner goes away at once.
    var round by remember { mutableStateOf(0) }
    // Which ones have been asked for in this run of the app. It outlives the re-read above,
    // because that is what tells a first refusal from Android having stopped asking.
    val alreadyAsked = remember { mutableStateListOf<String>() }
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { round++ }

    val missing = remember(round) { missingPermissions(context) }
    val exactAlarms = remember(round) { canScheduleExactAlarms(context) }
    val fullScreenAlarm = remember(round) { canUseFullScreen(context) }
    // Only a problem for somebody who wants the lock-screen alarm. Switched off in
    // Settings, a missing grant is not news.
    val wantsFullScreenAlarm by produceState(initialValue = false) {
        value = (context.applicationContext as DosedApp).settings.current().fullScreenAlarm
    }

    missing.forEach { want ->
        // Android stops showing the dialog after two refusals. Asking again would do nothing at
        // all, so the offer changes to the one route that still works.
        val askingWorks = activity == null ||
            ActivityCompat.shouldShowRequestPermissionRationale(activity, want.permission) ||
            want.permission !in alreadyAsked
        Banner(
            kind = BannerKind.Danger,
            text = want.message,
            detail = if (askingWorks) null else "Android has stopped asking, so it is set in Settings now.",
            actionLabel = if (askingWorks) "Allow" else "Settings",
            onAction = {
                if (askingWorks) {
                    if (want.permission !in alreadyAsked) alreadyAsked.add(want.permission)
                    launcher.launch(arrayOf(want.permission))
                } else {
                    context.openAppSettings()
                }
            },
        )
    }

    // The lock-screen alarm, which is special access from Android 14 and is the difference
    // between an alarm somebody wakes up to and a notification they find in the morning.
    if (!fullScreenAlarm && wantsFullScreenAlarm) {
        Banner(
            kind = BannerKind.Danger,
            text = "I can't show the alarm over the lock screen.",
            detail = "Android calls this full screen notifications, and it is off for DOSED.",
            actionLabel = "Allow",
            onAction = { context.openFullScreenAlarmSettings() },
        )
    }

    if (!exactAlarms) {
        Banner(
            kind = BannerKind.Danger,
            text = "I can't set an exact alarm, so a dose may be reminded about late.",
            actionLabel = "Allow",
            onAction = { context.openExactAlarmSettings() },
        )
    }
}

private class Wanted(val permission: String, val message: String)

private fun missingPermissions(context: Context): List<Wanted> = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(Wanted(Manifest.permission.POST_NOTIFICATIONS, "I can't show the dose alarm."))
    }
    // Every photograph in the app: the dose check, the pill photographs it matches against, a
    // bottle label, the pill box. It was missing from this list, so the only screen that ever
    // asked was the dose camera, and the walkthrough crashed on a phone that had not been
    // through one (crash, 2026-12-03).
    add(Wanted(Manifest.permission.CAMERA, "I can't photograph your pills."))
    add(Wanted(Manifest.permission.SEND_SMS, "I can't text your caregiver."))
}.filter {
    ContextCompat.checkSelfPermission(context, it.permission) != PackageManager.PERMISSION_GRANTED
}

/** Every runtime permission the app needs, granted or not, for the ask-for-all-of-them button. */
private fun wantedPermissions(): List<String> = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        add(Manifest.permission.POST_NOTIFICATIONS)
    }
    add(Manifest.permission.CAMERA)
    add(Manifest.permission.SEND_SMS)
}

private fun canScheduleExactAlarms(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
    val manager = context.getSystemService(AlarmManager::class.java) ?: return true
    return manager.canScheduleExactAlarms()
}

fun Context.openAppSettings() {
    startActivity(
        Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.fromParts("package", packageName, null),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
    )
}

private fun Context.openExactAlarmSettings() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        runCatching {
            startActivity(
                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                    .setData(Uri.fromParts("package", packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { openAppSettings() }
    } else {
        openAppSettings()
    }
}

/** The system's own internet panel, which is the only way a third-party app gets Wi-Fi switched on. */
fun Context.openWifiPanel() {
    runCatching {
        startActivity(
            Intent(Settings.Panel.ACTION_WIFI).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }.onFailure {
        runCatching {
            startActivity(
                Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }
    }
}

/** The system page that grants a full-screen alarm, which exists from Android 14. */
fun Context.openFullScreenAlarmSettings() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        runCatching {
            startActivity(
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
                    .setData(Uri.fromParts("package", packageName, null))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
        }.onFailure { openAppSettings() }
    } else {
        openAppSettings()
    }
}

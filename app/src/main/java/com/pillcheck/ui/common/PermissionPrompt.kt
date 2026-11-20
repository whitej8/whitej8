package com.pillcheck.ui.common

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext

/**
 * Asks for a permission at the moment they do the thing that needs it, rather than in a block
 * of switches at setup or at the moment the code first calls the API.
 *
 * The distinction matters for this app. "When the code needs it" would put the SEND_SMS prompt
 * at the first late dose -- three in the morning, phone face down, nobody to answer it -- and
 * the notification prompt at the first alarm, which by then has already failed to appear. So
 * each permission is asked at the setup step that makes it necessary: texts when they add the
 * first person to the SMS list, notifications when they set the first dose time. Both are
 * visible moments, both are before anything depends on the answer.
 *
 * The work goes through either way. A refused permission must not also throw away what they were
 * doing; [PermissionBanners] on Today is what keeps saying so afterwards.
 */
class PermissionAsk internal constructor(
    private val alreadyGranted: Boolean,
    private val request: (() -> Unit) -> Unit,
) {
    /** Runs [then], asking first if the permission is not granted yet. */
    fun ensure(then: () -> Unit) {
        if (alreadyGranted) then() else request(then)
    }
}

@Composable
fun rememberPermissionAsk(permission: String): PermissionAsk {
    val context = LocalContext.current
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }

    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) {
        val action = pending
        pending = null
        action?.invoke()
    }

    val granted = when (permission) {
        Manifest.permission.POST_NOTIFICATIONS ->
            // The permission does not exist before Android 13; there is nothing to ask for.
            Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
                PermissionWatch.notificationsGranted(context)

        Manifest.permission.SEND_SMS -> PermissionWatch.smsGranted(context)
        Manifest.permission.CAMERA -> PermissionWatch.cameraGranted(context)
        else -> false
    }

    return remember(granted, permission) {
        PermissionAsk(alreadyGranted = granted) { action ->
            pending = action
            launcher.launch(permission)
        }
    }
}

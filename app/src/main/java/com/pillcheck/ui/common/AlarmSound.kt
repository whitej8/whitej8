package com.pillcheck.ui.common

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

/**
 * Choose what the dose alarm sounds like.
 *
 * Silent is deliberately not on the list. A dose alarm that makes no sound is the failure this
 * app exists to prevent, and "none" in a sound picker is a one-tap way to switch the whole
 * thing off without ever meaning to.
 */
@Composable
fun AlarmSoundPicker(currentUri: String, onPicked: (String) -> Unit) {
    val context = LocalContext.current
    val picker = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        val picked: Uri? = result.data?.getParcelableExtra(
            RingtoneManager.EXTRA_RINGTONE_PICKED_URI,
        )
        // A null pick is "Default", which is stored as blank so it follows the phone rather
        // than pinning today's default for ever.
        onPicked(picked?.toString().orEmpty())
    }

    val name = remember(currentUri) {
        if (currentUri.isBlank()) {
            "The phone's own alarm sound"
        } else {
            runCatching {
                RingtoneManager.getRingtone(context, Uri.parse(currentUri))?.getTitle(context)
            }.getOrNull() ?: "A chosen sound"
        }
    }

    SectionCard("Alarm sound") {
        Caption("$name, at alarm volume, through Do Not Disturb.")
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = {
                val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
                    putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_ALARM)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Dose alarm sound")
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
                    putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true)
                    putExtra(
                        RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI,
                        Settings.System.DEFAULT_ALARM_ALERT_URI,
                    )
                    putExtra(
                        RingtoneManager.EXTRA_RINGTONE_EXISTING_URI,
                        currentUri.takeIf { it.isNotBlank() }
                            ?.let { runCatching { Uri.parse(it) }.getOrNull() },
                    )
                }
                runCatching { picker.launch(intent) }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Choose a sound") }
    }
}

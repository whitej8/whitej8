package com.pillcheck.ui.common

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

/**
 * Shows anything revoked that would stop the app doing its job, phrased by what breaks rather
 * than by the permission's name.
 *
 * Re-checked every time the screen resumes, because the usual way these go wrong is someone
 * turning one off in Android's settings long after setup, and nothing would otherwise notice.
 */
@Composable
fun PermissionBanners(
    hasRecipients: Boolean,
    exactAlarms: Boolean,
    fullScreenAlarmWanted: Boolean,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    // Bumped on resume to force a re-read: returning from Android's settings is exactly when
    // the answer changes.
    var refresh by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var smsAsked by remember { mutableStateOf(false) }
    val smsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { refresh++ }

    val gaps = remember(refresh, hasRecipients, exactAlarms, fullScreenAlarmWanted) {
        PermissionWatch.gaps(
            context = context,
            hasRecipients = hasRecipients,
            exactAlarms = exactAlarms,
            fullScreenAlarmWanted = fullScreenAlarmWanted,
        )
    }
    if (gaps.isEmpty()) return

    Column(modifier = modifier.fillMaxWidth()) {
        gaps.forEach { gap ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                ),
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(
                        gap.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        gap.consequence,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                    )
                    Spacer(Modifier.height(12.dp))
                    OutlinedButton(
                        onClick = {
                            val intent = gap.settingsIntent
                            when {
                                // SMS can still be asked for with the normal prompt, unless they
                                // has refused twice and Android stopped showing it.
                                gap.kind == PermissionWatch.Kind.SMS && !smsAsked -> {
                                    smsAsked = true
                                    smsLauncher.launch(Manifest.permission.SEND_SMS)
                                }

                                intent != null -> runCatching { context.startActivity(intent) }

                                else -> runCatching {
                                    context.startActivity(PermissionWatch.appSettings(context))
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text(gap.actionLabel) }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
}

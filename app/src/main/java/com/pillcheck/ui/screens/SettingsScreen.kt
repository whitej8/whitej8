package com.pillcheck.ui.screens

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pillcheck.PillCheckApp
import com.pillcheck.domain.AlertType
import com.pillcheck.domain.AppSettings
import com.pillcheck.domain.SmsRecipient
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.PermissionWatch
import com.pillcheck.ui.common.AlarmSoundPicker
import com.pillcheck.ui.common.SectionCard
import com.pillcheck.ui.common.SettingToggle
import com.pillcheck.update.UpdateChecker
import kotlinx.coroutines.launch

/**
 * Alert delay, the missed cutoff, the SMS list and what each recipient gets, the app lock, and
 * updates. Everything here is theirs.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()

    val settings by produceState(initialValue = AppSettings()) {
        graph.settings.settings.collect { value = it }
    }
    val recipients by produceState(initialValue = emptyList<SmsRecipient>()) {
        graph.sms.observeRecipients().collect { value = it }
    }

    var newNumber by remember { mutableStateOf("") }
    var newLabel by remember { mutableStateOf("") }
    var updateUrl by remember { mutableStateOf<String?>(null) }
    var updateStatus by remember { mutableStateOf<String?>(null) }

    // Adding a number is the moment the SMS permission starts to matter, so ask here rather
    // than relying on a button in setup that is easy to tap past.
    var smsGranted by remember { mutableStateOf(PermissionWatch.smsGranted(context)) }
    val smsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { smsGranted = it }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(16.dp))

        SectionCard("Alert delay") {
            Text(
                "${settings.alertDelayMinutes} minutes",
                style = MaterialTheme.typography.headlineMedium,
            )
            Caption(
                "How long the alarm waits before it sounds again, and how long before the late " +
                    "text goes out.",
            )
            Spacer(Modifier.height(8.dp))
            Slider(
                value = settings.alertDelayMinutes.toFloat(),
                onValueChange = { raw ->
                    scope.launch { graph.settings.setAlertDelayMinutes(raw.toInt()) }
                },
                onValueChangeFinished = {
                    scope.launch { graph.coordinator.rescheduleAll() }
                },
                valueRange = AppSettings.MIN_ALERT_DELAY_MINUTES.toFloat()..
                    AppSettings.MAX_ALERT_DELAY_MINUTES.toFloat(),
                steps = (
                    (AppSettings.MAX_ALERT_DELAY_MINUTES - AppSettings.MIN_ALERT_DELAY_MINUTES) /
                        AppSettings.ALERT_DELAY_STEP_MINUTES
                    ) - 1,
            )
            Caption(
                "15 to 240 minutes, in 5 minute steps. The 15 minute floor is there because " +
                    "Android limits background alarms to about one every 9 minutes, so a " +
                    "shorter repeat would be a number the app could not honour.",
            )
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("First dose of the day") {
            Text(
                FIRST_DOSE_CLOCK.format(settings.firstDoseTime),
                style = MaterialTheme.typography.headlineMedium,
            )
            Caption(
                "Where a proposed day starts. The rest of the doses divide the day evenly from " +
                    "here, so moving this moves all of them. Times already set are not touched.",
            )
            Spacer(Modifier.height(10.dp))
            Slider(
                value = settings.firstDoseMinuteOfDay.toFloat(),
                onValueChange = { raw ->
                    // Half hours: finer than that is false precision for a default.
                    val snapped = (raw / 30f).toInt() * 30
                    scope.launch { graph.settings.setFirstDoseMinuteOfDay(snapped) }
                },
                valueRange = 0f..(23 * 60 + 30).toFloat(),
                steps = 46,
            )
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("Missed cutoff") {
            val percent = (settings.missedCutoffFraction * 100).toInt()
            Caption(
                "A dose is Missed once the next one is closer than $percent% of the gap between " +
                    "them. With 9 AM and 9 PM doses that makes the morning dose Missed at " +
                    "${cutoffExample(settings.missedCutoffFraction)}.",
            )
            Spacer(Modifier.height(8.dp))
            Slider(
                value = settings.missedCutoffFraction,
                onValueChange = { raw ->
                    scope.launch { graph.settings.setMissedCutoffFraction(raw) }
                },
                onValueChangeFinished = { scope.launch { graph.coordinator.rescheduleAll() } },
                valueRange = 0.1f..0.5f,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Early window cap: ${settings.earlyWindowCapMinutes} minutes",
                style = MaterialTheme.typography.bodyLarge,
            )
            Slider(
                value = settings.earlyWindowCapMinutes.toFloat(),
                onValueChange = { raw ->
                    scope.launch { graph.settings.setEarlyWindowCapMinutes(raw.toInt()) }
                },
                valueRange = 5f..240f,
            )
            Caption("A dose opens the smaller of this and a quarter of the gap to the dose before it.")
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("Who gets texts") {
            if (recipients.isEmpty()) {
                Caption("Nobody yet. Nothing will be sent until a number is added.")
            }
            recipients.forEach { recipient ->
                Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                recipient.label.ifBlank { recipient.number },
                                style = MaterialTheme.typography.bodyLarge,
                            )
                            if (recipient.label.isNotBlank()) Caption(recipient.number)
                        }
                        OutlinedButton(onClick = {
                            scope.launch { graph.sms.delete(recipient.id) }
                        }) { Text("Remove") }
                    }
                    Spacer(Modifier.height(4.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        AlertType.entries.forEach { type ->
                            FilterChip(
                                selected = recipient.wants(type),
                                onClick = {
                                    scope.launch {
                                        val next = if (recipient.wants(type)) {
                                            recipient.enabledAlerts - type
                                        } else {
                                            recipient.enabledAlerts + type
                                        }
                                        graph.sms.save(recipient.copy(enabledAlerts = next))
                                    }
                                },
                                label = { Text(type.label) },
                            )
                        }
                    }
                }
                HorizontalDivider()
            }

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = newNumber,
                onValueChange = { newNumber = it },
                label = { Text("Phone number") },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = newLabel,
                onValueChange = { newLabel = it },
                label = { Text("Name (optional)") },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    scope.launch {
                        graph.sms.add(newNumber, newLabel)
                        newNumber = ""
                        newLabel = ""
                        if (!smsGranted) smsLauncher.launch(Manifest.permission.SEND_SMS)
                    }
                },
                enabled = newNumber.filter(Char::isDigit).length >= 7,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Add to the SMS list") }
            Spacer(Modifier.height(8.dp))
            Caption("Texts include medicine names. Recipients need nothing installed.")
            if (recipients.isNotEmpty() && !smsGranted) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Texts are not allowed, so nothing will reach this list.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = { smsLauncher.launch(Manifest.permission.SEND_SMS) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Allow texts") }
            }
        }

        Spacer(Modifier.height(12.dp))
        AlarmSoundPicker(
            currentUri = settings.alarmSoundUri,
            onPicked = { uri ->
                scope.launch {
                    graph.settings.setAlarmSound(uri)
                    // The sound lives on the notification channel, and a channel's sound is
                    // fixed once Android has seen it, so the channel is rebuilt here rather
                    // than at the next cold start.
                    val current = graph.settings.current()
                    graph.notifications.ensureChannels(
                        alarmSoundUri = current.alarmSoundUri,
                        serial = current.alarmChannelSerial,
                    )
                }
            },
        )

        Spacer(Modifier.height(12.dp))
        SectionCard("This phone") {
            SettingToggle(
                title = "Lock with biometrics",
                subtitle = "Ask for a fingerprint or face when the app opens.",
                checked = settings.appLockEnabled,
                onCheckedChange = { scope.launch { graph.settings.setAppLock(it) } },
            )
            SettingToggle(
                title = "Full-screen alarm",
                subtitle = "Takes over the lock screen at dose time.",
                checked = settings.fullScreenAlarm,
                onCheckedChange = { wanted ->
                    scope.launch { graph.settings.setFullScreenAlarm(wanted) }
                    // Android 14 reserves this for clocks and diallers unless it is granted by
                    // hand, so send them straight there rather than leaving a toggle that lies.
                    if (wanted && !PermissionWatch.canUseFullScreenIntent(context)) {
                        PermissionWatch.fullScreenIntentSettings(context)?.let { intent ->
                            runCatching { context.startActivity(intent) }
                        }
                    }
                },
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Refill pop-ups: ${settings.refillReminderLeadMinutes} min before the first dose",
                style = MaterialTheme.typography.bodyLarge,
            )
            Slider(
                value = settings.refillReminderLeadMinutes.toFloat(),
                onValueChange = { raw ->
                    scope.launch { graph.settings.setRefillReminderLeadMinutes(raw.toInt()) }
                },
                onValueChangeFinished = { scope.launch { graph.coordinator.rescheduleAll() } },
                valueRange = 0f..240f,
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "Ask about travel beyond ${settings.travelDistanceMiles} miles",
                style = MaterialTheme.typography.bodyLarge,
            )
            Slider(
                value = settings.travelDistanceMiles.toFloat(),
                onValueChange = { raw ->
                    scope.launch { graph.settings.setTravelDistanceMiles(raw.toInt()) }
                },
                valueRange = 25f..1_000f,
            )
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("Updates") {
            Caption(
                "Dosed is sideloaded, so it checks a release URL instead of a store. Every " +
                    "release is signed with the same key; Android refuses one that is not.",
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = updateUrl ?: settings.updateManifestUrl,
                onValueChange = { updateUrl = it },
                label = { Text("Release manifest URL") },
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = {
                    scope.launch {
                        updateUrl?.let { graph.settings.setUpdateManifestUrl(it) }
                        updateStatus = when (val outcome = graph.updates.check(force = true)) {
                            is UpdateChecker.Outcome.Available ->
                                "Version ${outcome.release.versionName} is available."
                            UpdateChecker.Outcome.UpToDate -> "Up to date."
                            UpdateChecker.Outcome.NotConfigured -> "No release URL set."
                            is UpdateChecker.Outcome.Failed -> outcome.reason
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Check for an update") }
            updateStatus?.let {
                Spacer(Modifier.height(8.dp))
                Caption(it)
            }
            if (!PermissionWatch.canInstallPackages(context)) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Android will not let Dosed install an update until you allow it to.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.error,
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        runCatching {
                            context.startActivity(PermissionWatch.installSources(context))
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Allow installing updates") }
            }
            Spacer(Modifier.height(8.dp))
            Caption("Installed: ${graph.updates.currentVersionName}")
        }

        Spacer(Modifier.height(24.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
        Spacer(Modifier.height(24.dp))
    }
}

/** The spec's worked example, recomputed for whatever fraction they pick. */
private fun cutoffExample(fraction: Float): String {
    val gapHours = 12.0
    val cutoffHour = 9 + gapHours * (1 - fraction)
    val hour = cutoffHour.toInt()
    val minutes = ((cutoffHour - hour) * 60).toInt()
    val suffix = if (hour >= 12) "PM" else "AM"
    val display = if (hour > 12) hour - 12 else hour
    return "%d:%02d %s".format(display, minutes, suffix)
}

/** "9:00 AM" -- the first dose of a proposed day, in the settings card. */
private val FIRST_DOSE_CLOCK: java.time.format.DateTimeFormatter =
    java.time.format.DateTimeFormatter.ofPattern("h:mm a", java.util.Locale.US)

package com.pillcheck.ui.patient

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import com.pillcheck.domain.HeldDosePolicy
import com.pillcheck.domain.Household
import com.pillcheck.domain.HouseholdSettings
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.SectionCard
import com.pillcheck.ui.common.SettingToggle
import com.pillcheck.vision.GeminiNanoSecondOpinion
import kotlinx.coroutines.launch

/**
 * She owns all of this: the med list, the schedule, the alert timing, what the watcher phone
 * gets to see, how long photos live, the app lock, and unpairing.
 */
@Composable
fun SettingsScreen(onOpenHome: () -> Unit, onBack: () -> Unit, onUnpaired: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()
    var confirmUnpair by remember { mutableStateOf(false) }

    val settings by produceState(initialValue = HouseholdSettings()) {
        graph.settings.settings.collect { value = it }
    }
    val household by produceState<Household?>(initialValue = null) {
        graph.household.observe().collect { value = it }
    }
    val homeConfigured by produceState(initialValue = false) {
        graph.settings.homeConfigured.collect { value = it }
    }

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
                "How long the reminder waits before it sounds again, and how long the watcher " +
                    "phone waits before it alerts.",
            )
            Spacer(Modifier.height(8.dp))
            Slider(
                value = settings.alertDelayMinutes.toFloat(),
                onValueChange = { raw ->
                    scope.launch { graph.settings.setAlertDelayMinutes(raw.toInt()) }
                },
                onValueChangeFinished = {
                    scope.launch {
                        graph.schedule.publishSchedule()
                        graph.coordinator.rescheduleAll()
                    }
                },
                valueRange = HouseholdSettings.MIN_ALERT_DELAY_MINUTES.toFloat()..
                    HouseholdSettings.MAX_ALERT_DELAY_MINUTES.toFloat(),
                steps = (
                    (
                        HouseholdSettings.MAX_ALERT_DELAY_MINUTES -
                            HouseholdSettings.MIN_ALERT_DELAY_MINUTES
                        ) / HouseholdSettings.ALERT_DELAY_STEP_MINUTES
                    ) - 1,
            )
            Caption("5 to 240 minutes, in 5 minute steps. A dose time can override it.")
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("What the watcher phone sees") {
            Caption("It always sees dose times, labels and whether a dose was logged.")
            SettingToggle(
                title = "Share med names",
                subtitle = "Off by default. With it off, an override reads \"1 missing\", not which pill.",
                checked = settings.shareMedNames,
                onCheckedChange = {
                    scope.launch {
                        graph.settings.setShareMedNames(it)
                        graph.schedule.publishSchedule()
                    }
                },
            )
            SettingToggle(
                title = "Share photos",
                subtitle = "Photos never sync automatically. This only lets you send one by hand.",
                checked = settings.sharePhotos,
                onCheckedChange = { scope.launch { graph.settings.setSharePhotos(it) } },
            )
            SettingToggle(
                title = "Second alert if still not logged",
                subtitle = "A second alert one more alert delay later, instead of just the one.",
                checked = settings.escalateSecondAlert,
                onCheckedChange = {
                    scope.launch {
                        graph.settings.setEscalateSecondAlert(it)
                        graph.schedule.publishSchedule()
                    }
                },
            )
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("Photos") {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "Keep for ${settings.photoRetentionDays} days",
                    style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.weight(1f),
                )
            }
            Slider(
                value = settings.photoRetentionDays.toFloat(),
                onValueChange = {
                    scope.launch { graph.settings.setPhotoRetentionDays(it.toInt()) }
                },
                valueRange = 1f..180f,
            )
            Caption("Dose photos auto-delete after this. They never leave this phone.")
        }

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
                subtitle = "Takes over the lock screen at dose time. Needs a system permission.",
                checked = settings.fullScreenAlarm,
                onCheckedChange = { scope.launch { graph.settings.setFullScreenAlarm(it) } },
            )
            if (GeminiNanoSecondOpinion.looksLikeSupportedDevice()) {
                SettingToggle(
                    title = "Second opinion on-device",
                    subtitle = "Asks the phone's own model when the check is unsure. Still never leaves the phone.",
                    checked = settings.secondOpinionEnabled,
                    onCheckedChange = { scope.launch { graph.settings.setSecondOpinion(it) } },
                )
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("A dose the doctor said to skip") {
            val holdByPhoto = settings.heldDosePolicy == HeldDosePolicy.EMPTY_PALM_PHOTO
            SettingToggle(
                title = "Log a held dose with an empty-palm photo",
                subtitle = if (holdByPhoto) {
                    "Photograph an empty palm and it logs as Held, with no alert."
                } else {
                    "The dose just closes as Missed at the next dose time."
                },
                checked = holdByPhoto,
                onCheckedChange = { enabled ->
                    scope.launch {
                        graph.settings.setHeldDosePolicy(
                            if (enabled) HeldDosePolicy.EMPTY_PALM_PHOTO
                            else HeldDosePolicy.CLOSE_AS_MISSED,
                        )
                    }
                },
            )
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("Home") {
            Caption(
                if (homeConfigured) {
                    "Home is set, so \"Take at home\" is offered when you're away."
                } else {
                    "Set a home to turn on \"Take at home\". Your home Wi-Fi and pin stay on " +
                        "this phone."
                },
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onOpenHome, modifier = Modifier.fillMaxWidth()) {
                Text(if (homeConfigured) "Home and trips" else "Set up home")
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("Pairing") {
            Caption(
                when {
                    household == null -> "Not paired. The watcher phone gets no alerts."
                    household?.isPaired == true -> "Paired. The watcher phone gets alerts and a read-only log."
                    else -> "Unpaired."
                },
            )
            if (household != null) {
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = { confirmUnpair = true },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Unpair") }
            }
        }

        Spacer(Modifier.height(24.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
        Spacer(Modifier.height(24.dp))
    }

    if (confirmUnpair) {
        AlertDialog(
            onDismissRequest = { confirmUnpair = false },
            title = { Text("Unpair the watcher phone?") },
            text = {
                Text(
                    "It stops getting alerts straight away, and it is told so — silence " +
                        "should never read as missed doses.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmUnpair = false
                    scope.launch {
                        graph.household.unpair()
                        onUnpaired()
                    }
                }) { Text("Unpair") }
            },
            dismissButton = {
                TextButton(onClick = { confirmUnpair = false }) { Text("Keep paired") }
            },
        )
    }
}

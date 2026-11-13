package com.pillcheck.ui.screens

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pillcheck.PillCheckApp
import com.pillcheck.domain.Medication
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.PrimaryAction
import com.pillcheck.ui.common.SectionCard
import kotlinx.coroutines.launch

/**
 * Setup, in the spec's order: medicines, dose times, alert delay and SMS numbers, optionally
 * home, then permissions.
 *
 * Every permission is explained by what breaks without it, because each one is something a
 * battery manager or a system dialog can take away later. Location is not here: it is asked when
 * she sets home, which is the first moment it does anything.
 */
@Composable
fun SetupScreen(
    onDone: () -> Unit,
    onAddMeds: () -> Unit,
    onAddDoseTimes: () -> Unit,
    onSetHome: () -> Unit,
    onSettings: () -> Unit,
) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()

    var notifications by remember { mutableStateOf(graph.notifications.canPost) }
    var sms by remember { mutableStateOf(graph.smsSender.hasPermission) }
    var exactAlarms by remember { mutableStateOf(graph.alarms.canScheduleExact) }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { notifications = it }
    val smsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { sms = it }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    val meds by produceState(initialValue = emptyList<Medication>()) {
        graph.medications.observeMedications().collect { value = it }
    }
    val doseTimes by produceState(initialValue = 0) {
        graph.prescription.observeSlots().collect { value = it.size }
    }
    val recipients by produceState(initialValue = 0) {
        graph.sms.observeRecipients().collect { value = it.size }
    }

    val enrolled = meds.count { it.enrolled }
    val ready = enrolled > 0 && doseTimes > 0 && notifications

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
    ) {
        Text("Set up Pill Check", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(8.dp))
        Caption("Four steps. The first two are the ones that matter.")
        Spacer(Modifier.height(16.dp))

        SectionCard("1. Medicines") {
            Caption(
                if (meds.isEmpty()) {
                    "Add each medicine and take 8 to 10 photos of it, so the check has something " +
                        "to compare against."
                } else {
                    "$enrolled of ${meds.size} enrolled."
                },
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onAddMeds, modifier = Modifier.fillMaxWidth()) {
                Text(if (meds.isEmpty()) "Add medicines" else "Medicines")
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("2. Dose times") {
            Caption(
                if (doseTimes == 0) {
                    "Add as many as she needs, each with the medicines to take."
                } else {
                    "$doseTimes dose times."
                },
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onAddDoseTimes, modifier = Modifier.fillMaxWidth()) {
                Text(if (doseTimes == 0) "Add dose times" else "Dose times")
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("3. Alert delay and texts") {
            Caption(
                if (recipients == 0) {
                    "Nobody is on the SMS list yet, so no one will be told about a late dose."
                } else {
                    "$recipients on the SMS list."
                },
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onSettings, modifier = Modifier.fillMaxWidth()) {
                Text("Alert delay and SMS numbers")
            }
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("4. Home (optional)") {
            Caption(
                "Setting a home turns on \"Take at home\", so a dose can wait until she gets " +
                    "back. Location is asked here and stays on this phone.",
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onSetHome, modifier = Modifier.fillMaxWidth()) {
                Text("Set up home")
            }
        }

        Spacer(Modifier.height(20.dp))
        Text("Permissions", style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(8.dp))

        SectionCard("Notifications") {
            Caption(
                if (notifications) "Granted." else "Without this there is no alarm at all.",
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (notifications) "Granted" else "Allow notifications") }
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("Texts") {
            Caption(
                if (sms) {
                    "Granted. Texts go from this phone's SIM; carrier rates follow her plan."
                } else {
                    "Without this nobody is told when a dose is late or missed."
                },
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = { smsLauncher.launch(Manifest.permission.SEND_SMS) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (sms) "Granted" else "Allow texts") }
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("Camera") {
            Caption("The photo is the proof, and it is never stored.")
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = { cameraLauncher.launch(Manifest.permission.CAMERA) },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Allow camera") }
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("Exact alarms") {
            Caption(
                if (exactAlarms) {
                    "Granted."
                } else {
                    "Without this the alarm and the late text drift by minutes or hours."
                },
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        runCatching {
                            context.startActivity(
                                Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM),
                            )
                        }
                    }
                    exactAlarms = graph.alarms.canScheduleExact
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (exactAlarms) "Granted" else "Open alarm settings") }
        }

        Spacer(Modifier.height(12.dp))
        SectionCard("Battery") {
            Caption(
                "Exempting Pill Check from battery optimisation is what keeps a 6 a.m. alarm " +
                    "alive on a phone that aggressively kills background apps.",
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(
                                Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                Uri.parse("package:${context.packageName}"),
                            ),
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Exempt from battery optimisation") }
        }

        Spacer(Modifier.height(24.dp))
        PrimaryAction(
            text = "Done",
            enabled = ready,
            onClick = {
                scope.launch {
                    graph.settings.setOnboarded(true)
                    graph.coordinator.rescheduleAll()
                    graph.coordinator.announceResetIfFresh()
                    onDone()
                }
            },
        )
        if (!ready) {
            Spacer(Modifier.height(8.dp))
            Caption("At least one enrolled medicine, one dose time and notifications are needed.")
        }
        Spacer(Modifier.height(24.dp))
    }
}

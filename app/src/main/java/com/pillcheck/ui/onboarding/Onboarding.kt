package com.pillcheck.ui.onboarding

import android.Manifest
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.pillcheck.PillCheckApp
import com.pillcheck.data.repo.HouseholdRepository
import com.pillcheck.domain.Role
import com.pillcheck.pairing.QrGenerator
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.PrimaryAction
import com.pillcheck.ui.common.QrScanner
import com.pillcheck.ui.common.SectionCard
import kotlinx.coroutines.launch

/** One APK, two roles, picked once at first launch. */
@Composable
fun RoleScreen(onPatient: () -> Unit, onWatcher: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Text("Pill Check", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(8.dp))
        Caption("Which phone is this?")
        Spacer(Modifier.height(32.dp))

        PrimaryAction("This is her phone") {
            scope.launch {
                graph.settings.setRole(Role.PATIENT)
                onPatient()
            }
        }
        Spacer(Modifier.height(16.dp))
        OutlinedButton(
            onClick = {
                scope.launch {
                    graph.settings.setRole(Role.WATCHER)
                    onWatcher()
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("This is the watcher phone") }

        Spacer(Modifier.height(32.dp))
        Caption(
            "Her phone holds the med list, the schedule, the camera and the photos. The watcher " +
                "phone gets alerts and a read-only log.",
        )
    }
}

/** Patient side of pairing: show the QR. The code is one-shot and expires in ten minutes. */
@Composable
fun PatientPairScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    var state by remember { mutableStateOf<HouseholdRepository.PairingState?>(null) }

    LaunchedEffect(Unit) { state = graph.household.startPairing() }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
    ) {
        Text("Pair the watcher phone", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(16.dp))

        when (val current = state) {
            null -> Caption("Setting up…")

            is HouseholdRepository.PairingState.RelayUnavailable -> SectionCard("No relay yet") {
                Caption(
                    "This build has no Firebase config, so the watcher phone can't be paired. " +
                        "Everything on this phone still works: reminders, the pill check and " +
                        "the log. Add google-services.json and reinstall to turn on alerts.",
                )
            }

            is HouseholdRepository.PairingState.Failed -> SectionCard("Couldn't pair") {
                Caption(current.message)
            }

            is HouseholdRepository.PairingState.ShowingCode -> {
                val bitmap = remember(current.qrPayload) {
                    QrGenerator.render(current.qrPayload)
                }
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = "Pairing code",
                    modifier = Modifier.size(280.dp).align(Alignment.CenterHorizontally),
                )
                Spacer(Modifier.height(16.dp))
                Caption("Scan this from the watcher phone. The code works once and expires in ten minutes.")
            }
        }

        Spacer(Modifier.height(32.dp))
        PrimaryAction("Continue", onDone)
    }
}

/** Watcher side of pairing. */
@Composable
fun WatcherScanScreen(onPaired: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<String?>(null) }
    var cameraGranted by remember { mutableStateOf(false) }

    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { cameraGranted = it }

    LaunchedEffect(Unit) { permission.launch(Manifest.permission.CAMERA) }

    if (!cameraGranted) {
        Column(modifier = Modifier.fillMaxSize().padding(24.dp)) {
            Text("Scan her code", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(16.dp))
            Caption("Camera access is needed once, just to read the pairing code.")
            Spacer(Modifier.height(24.dp))
            PrimaryAction("Allow camera") { permission.launch(Manifest.permission.CAMERA) }
        }
        return
    }

    Box(modifier = Modifier.fillMaxSize()) {
        QrScanner(onScanned = { raw ->
            scope.launch {
                val ok = graph.household.completePairing(raw)
                if (ok) {
                    graph.coordinator.rescheduleAll()
                    onPaired()
                } else {
                    message = "That code didn't work. Ask her to show a fresh one."
                }
            }
        })

        message?.let {
            Column(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                verticalArrangement = Arrangement.Bottom,
            ) {
                SectionCard { Caption(it) }
            }
        }
    }
}

/**
 * Permissions, in the order they matter. Each one is explained in terms of what breaks without
 * it, because every one of them is something a battery optimiser or a system dialog can take
 * away later.
 */
@Composable
fun PermissionsScreen(role: Role, onDone: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()

    var notifications by remember { mutableStateOf(graph.notifications.canPost) }
    var exactAlarms by remember { mutableStateOf(graph.alarms.canScheduleExact) }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { notifications = it }

    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { }

    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()),
    ) {
        Text("Permissions", style = MaterialTheme.typography.headlineMedium)
        Spacer(Modifier.height(16.dp))

        SectionCard("Notifications") {
            Caption(
                if (notifications) "Granted."
                else "Without this there are no reminders and no alerts at all.",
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
        SectionCard("Exact alarms") {
            Caption(
                if (exactAlarms) "Granted."
                else "Without this the reminder and the late alert drift by minutes or hours.",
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
                "Samsung and Xiaomi kill background apps aggressively. Exempting Pill Check is " +
                    "what keeps a 3 a.m. alarm alive.",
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

        if (role == Role.PATIENT) {
            Spacer(Modifier.height(12.dp))
            SectionCard("Camera") {
                Caption("The dose photo is the proof. Nothing is stored anywhere but this phone.")
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = { cameraLauncher.launch(Manifest.permission.CAMERA) },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Allow camera") }
            }

            Spacer(Modifier.height(12.dp))
            SectionCard("Location — only if you set a home") {
                Caption(
                    "\"Take at home\" needs to know when you get back. Android requires " +
                        "\"Allow all the time\" to read which Wi-Fi you're on. Your location " +
                        "never leaves this phone — the watcher phone only sees a due time.",
                )
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = {
                        locationLauncher.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                            ),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Allow location") }
                Spacer(Modifier.height(8.dp))
                Caption(
                    "Android asks for \"all the time\" separately, in system settings, after " +
                        "you allow it once here.",
                )
                Spacer(Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                            locationLauncher.launch(
                                arrayOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION),
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Allow all the time") }
            }
        }

        Spacer(Modifier.height(32.dp))
        PrimaryAction("Done") {
            scope.launch {
                graph.settings.setOnboarded(true)
                graph.coordinator.rescheduleAll()
                onDone()
            }
        }
    }
}

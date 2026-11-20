package com.pillcheck.ui.screens

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.pillcheck.PillCheckApp
import com.pillcheck.domain.AppSettings
import com.pillcheck.domain.Medication
import com.pillcheck.domain.Place
import com.pillcheck.ui.common.AlarmSoundPicker
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.PermissionWatch
import com.pillcheck.ui.common.PrimaryAction
import com.pillcheck.ui.common.SectionCard
import com.pillcheck.ui.common.SettingToggle
import com.pillcheck.ui.common.rememberPermissionAsk
import kotlinx.coroutines.launch

/**
 * The steps, in the order they are walked.
 *
 * [MEDICINES] and [PHOTOS] hand the whole screen to the import and the camera; the rest the
 * wizard draws itself, with its own progress bar and Next.
 */
private enum class Step { MEDICINES, PHOTOS, HOME, TEXTS, ALARM, PERMISSIONS, FINISH }

/** Within [Step.MEDICINES]: which way in is on screen. */
private enum class AddMode { PDF, OTHER_WAYS, BOTTLE, BY_HAND }

/**
 * Setup as one continuous walk-through.
 *
 * It used to be a list of cards that sent you out to a different screen for each one and
 * expected you back. That made the back stack part of the flow: rotating the phone restarted it
 * at the file picker, and each step ended by dropping you somewhere that did not know it was
 * part of setup. Everything now happens inside this screen, so there is one way forward, one
 * way back, and nothing to lose on the way.
 *
 * It opens on the file picker rather than on a menu of ways to add medicines, because a
 * prescription export is the one that gets the whole list in at once. The other two ways appear
 * if that is backed out of, not before -- a choice offered up front is a decision to make
 * before anything has happened, and whoever most needs this app is the least able to make it.
 */
@Composable
fun SetupScreen(onDone: () -> Unit) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    var stepIndex by rememberSaveable { mutableIntStateOf(0) }
    var addMode by rememberSaveable { mutableStateOf(AddMode.PDF) }

    // Permissions and the exact-alarm grant are changed outside this app, so they are re-read
    // when it resumes rather than captured once.
    var refresh by remember { mutableIntStateOf(0) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val meds by produceState(initialValue = emptyList<Medication>()) {
        graph.medications.observeMedications().collect { value = it }
    }
    val doseTimes by produceState(initialValue = 0) {
        graph.prescription.observeSlots().collect { value = it.size }
    }
    val recipients by produceState(initialValue = 0) {
        graph.sms.observeRecipients().collect { value = it.size }
    }
    val settings by produceState(initialValue = AppSettings()) {
        graph.settings.settings.collect { value = it }
    }

    val gaps = remember(refresh, recipients, settings.fullScreenAlarm) {
        PermissionWatch.gaps(
            context = context,
            hasRecipients = recipients > 0,
            exactAlarms = graph.alarms.canScheduleExact,
            fullScreenAlarmWanted = settings.fullScreenAlarm,
        )
    }

    // The permission sweep exists only when it has something to say: each one is asked at the
    // step that needs it, so a run where they were all granted never sees this step.
    val steps = remember(gaps.isEmpty()) {
        Step.entries.filter { it != Step.PERMISSIONS || gaps.isNotEmpty() }
    }
    val step = steps[stepIndex.coerceIn(0, steps.lastIndex)]

    fun advance() {
        stepIndex = (stepIndex + 1).coerceAtMost(steps.lastIndex)
    }

    fun back() {
        stepIndex = (stepIndex - 1).coerceAtLeast(0)
    }

    // ---------------------------------------------------------------- full-screen steps

    if (step == Step.MEDICINES) {
        when (addMode) {
            AddMode.PDF -> {
                ImportScreen(
                    onDone = { advance() },
                    // Backing out of the picker is not backing out of setup: it is how the
                    // other two ways in get offered.
                    onBack = { addMode = AddMode.OTHER_WAYS },
                )
                return
            }

            AddMode.BOTTLE -> {
                BottleScanScreen(
                    onDone = { addMode = AddMode.OTHER_WAYS },
                    onBack = { addMode = AddMode.OTHER_WAYS },
                )
                return
            }

            AddMode.BY_HAND -> {
                MedsScreen(
                    onEnroll = { advance() },
                    onImport = { addMode = AddMode.PDF },
                    onScanBottle = { addMode = AddMode.BOTTLE },
                    onBack = { addMode = AddMode.OTHER_WAYS },
                )
                return
            }

            AddMode.OTHER_WAYS -> Unit // drawn with the wizard chrome below
        }
    }

    if (step == Step.PHOTOS) {
        val needsPhotos = meds.filterNot { it.enrolled }
        val cameraAsk = rememberPermissionAsk(Manifest.permission.CAMERA)
        val cameraGranted = remember(refresh) { PermissionWatch.cameraGranted(context) }
        if (needsPhotos.isNotEmpty() && cameraGranted) {
            EnrollScreen(medId = needsPhotos.first().id, onDone = { advance() })
            return
        }
        if (needsPhotos.isNotEmpty()) {
            WizardFrame(
                stepIndex = stepIndex,
                stepCount = steps.size,
                primaryLabel = "Allow the camera",
                onPrimary = { cameraAsk.ensure { refresh++ } },
                onBack = ::back,
            ) {
                Text("Photographs", style = MaterialTheme.typography.headlineLarge)
                Spacer(Modifier.height(14.dp))
                Caption(
                    "Each medicine is photographed once so a dose can be checked against it. " +
                        "The photographs never leave this phone.",
                )
            }
            return
        }
    }

    // ---------------------------------------------------------------- wizard-drawn steps

    when (step) {
        Step.MEDICINES -> WizardFrame(
            stepIndex = stepIndex,
            stepCount = steps.size,
            primaryLabel = if (meds.isEmpty()) null else "Next",
            onPrimary = if (meds.isEmpty()) null else ::advance,
            onBack = null,
        ) {
            Text("Your medicines", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(14.dp))
            Caption(
                if (meds.isEmpty()) {
                    "Nothing added yet. Any of these will do it."
                } else {
                    "${meds.size} added so far. Add more, or carry on."
                },
            )
            Spacer(Modifier.height(20.dp))
            OutlinedButton(
                onClick = { addMode = AddMode.PDF },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Import a prescription PDF") }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { addMode = AddMode.BOTTLE },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Photograph a pill bottle") }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { addMode = AddMode.BY_HAND },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Type one in") }
            if (meds.isNotEmpty()) {
                Spacer(Modifier.height(20.dp))
                // Supplements and anything over the counter: they are taken at the same time
                // and they are in the same hand, so leaving them out makes the pill count
                // wrong at every dose.
                Caption(
                    "Add vitamins, supplements and anything over the counter here too. " +
                        "They are in the same handful, so the check counts them.",
                )
            }
        }

        Step.PHOTOS -> WizardFrame(
            stepIndex = stepIndex,
            stepCount = steps.size,
            primaryLabel = "Next",
            onPrimary = ::advance,
            onBack = ::back,
        ) {
            Text("Photographs", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(14.dp))
            Caption("Every medicine has the photographs it needs.")
        }

        Step.HOME -> HomeStep(
            stepIndex = stepIndex,
            stepCount = steps.size,
            onNext = ::advance,
            onBack = ::back,
            refreshKey = refresh,
            onRefresh = { refresh++ },
        )

        Step.TEXTS -> TextsStep(
            stepIndex = stepIndex,
            stepCount = steps.size,
            recipients = recipients,
            onAdd = { number -> scope.launch { graph.sms.add(number, "") } },
            onNext = ::advance,
            onBack = ::back,
        )

        Step.ALARM -> WizardFrame(
            stepIndex = stepIndex,
            stepCount = steps.size,
            primaryLabel = "Next",
            onPrimary = ::advance,
            onBack = ::back,
        ) {
            Text("The alarm", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(14.dp))
            AlarmSoundPicker(
                currentUri = settings.alarmSoundUri,
                onPicked = { uri ->
                    scope.launch {
                        graph.settings.setAlarmSound(uri)
                        val current = graph.settings.current()
                        graph.notifications.ensureChannels(
                            alarmSoundUri = current.alarmSoundUri,
                            serial = current.alarmChannelSerial,
                        )
                    }
                },
            )
            Spacer(Modifier.height(16.dp))
            SettingToggle(
                title = "Fill the screen",
                subtitle = "The alarm takes over the screen like a clock alarm, even locked. " +
                    "Harder to swipe past, and harder to sleep through.",
                checked = settings.fullScreenAlarm,
                onCheckedChange = { on -> scope.launch { graph.settings.setFullScreenAlarm(on) } },
            )
        }

        Step.PERMISSIONS -> PermissionsStep(
            stepIndex = stepIndex,
            stepCount = steps.size,
            gaps = gaps,
            context = context,
            onNext = ::advance,
            onBack = ::back,
            onRefresh = { refresh++ },
        )

        Step.FINISH -> WizardFrame(
            stepIndex = stepIndex,
            stepCount = steps.size,
            primaryLabel = "Get Dosed",
            onPrimary = {
                scope.launch {
                    graph.settings.setOnboarded(true)
                    graph.coordinator.rescheduleAll()
                    graph.coordinator.announceResetIfFresh()
                    onDone()
                }
            },
            onBack = ::back,
        ) {
            Text("Ready", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(14.dp))
            Caption(
                "${meds.size} ${if (meds.size == 1) "medicine" else "medicines"}, " +
                    "$doseTimes dose ${if (doseTimes == 1) "time" else "times"}, " +
                    "$recipients on the text list.",
            )
        }
    }
}

/**
 * The chrome every wizard-drawn step shares: how far along, the body, one way on, one way back.
 *
 * The step number is deliberately not written out. The bar says how far along they are, and a
 * count that changes when a permission turns out to be granted says less than nothing.
 */
@Composable
private fun WizardFrame(
    stepIndex: Int,
    stepCount: Int,
    primaryLabel: String?,
    onPrimary: (() -> Unit)?,
    onBack: (() -> Unit)?,
    body: @Composable () -> Unit,
) {
    Column(modifier = Modifier.fillMaxSize().padding(16.dp)) {
        LinearProgressIndicator(
            progress = { (stepIndex + 1).toFloat() / stepCount },
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(24.dp))
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState()),
        ) {
            body()
            Spacer(Modifier.height(24.dp))
        }
        if (primaryLabel != null && onPrimary != null) {
            PrimaryAction(primaryLabel, onClick = onPrimary)
        }
        if (onBack != null) {
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
        }
        Spacer(Modifier.height(8.dp))
    }
}

/** Home, set from the network the phone is on right now. */
@Composable
private fun HomeStep(
    stepIndex: Int,
    stepCount: Int,
    onNext: () -> Unit,
    onBack: () -> Unit,
    refreshKey: Int,
    onRefresh: () -> Unit,
) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val scope = rememberCoroutineScope()
    var saved by remember { mutableStateOf<String?>(null) }

    val locationGranted = remember(refreshKey) { graph.presence.hasLocationPermission }
    val location = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { onRefresh() }

    val home by produceState<Place?>(initialValue = null, key1 = refreshKey, key2 = saved) {
        value = graph.places.home()
    }
    val wifi = remember(locationGranted, saved) { graph.presence.currentWifi() }

    WizardFrame(
        stepIndex = stepIndex,
        stepCount = stepCount,
        // Nothing here is required, so the button says so rather than pretending otherwise.
        primaryLabel = if (home == null) "Skip" else "Next",
        onPrimary = onNext,
        onBack = onBack,
    ) {
        Text("Home", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(14.dp))
        Caption(
            "A dose you are out for can wait until you are back instead of being missed. " +
                "Home is matched by the router, and the address never leaves this phone.",
        )
        Spacer(Modifier.height(20.dp))

        if (!locationGranted) {
            SectionCard("Location is needed to read the Wi-Fi name") {
                Caption("Android will not say which network the phone is on without it.")
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = {
                        location.launch(
                            arrayOf(
                                Manifest.permission.ACCESS_FINE_LOCATION,
                                Manifest.permission.ACCESS_COARSE_LOCATION,
                            ),
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Allow location") }
            }
            return@WizardFrame
        }

        SectionCard(home?.let { "Home is set" } ?: "Not set yet") {
            Caption(
                saved
                    ?: wifi?.ssid?.let { "This phone is on \"$it\" right now." }
                    ?: "Not on Wi-Fi. Connect to the home network first.",
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(
                onClick = {
                    scope.launch {
                        val at = graph.travel.lastLocation()
                        graph.places.saveHome(
                            wifiSsid = wifi?.ssid,
                            wifiBssid = wifi?.bssid,
                            latitude = at?.latitude,
                            longitude = at?.longitude,
                        )
                        graph.travel.syncFences()
                        saved = "Saved. Home is matched by router ID, not just the name."
                    }
                },
                enabled = wifi != null,
                modifier = Modifier.fillMaxWidth(),
            ) { Text("Use where I am as home") }
        }
    }
}

/** Who gets a text when a dose goes late or missed. One number is enough to start. */
@Composable
private fun TextsStep(
    stepIndex: Int,
    stepCount: Int,
    recipients: Int,
    onAdd: (String) -> Unit,
    onNext: () -> Unit,
    onBack: () -> Unit,
) {
    var number by rememberSaveable { mutableStateOf("") }
    val smsAsk = rememberPermissionAsk(Manifest.permission.SEND_SMS)

    WizardFrame(
        stepIndex = stepIndex,
        stepCount = stepCount,
        primaryLabel = if (recipients == 0) "Skip" else "Next",
        onPrimary = onNext,
        onBack = onBack,
    ) {
        Text("Who gets told", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(14.dp))
        Caption(
            if (recipients == 0) {
                "Nobody yet, so a missed dose would be as quiet as one taken on time. " +
                    "A phone number here gets a text when one goes late or missed."
            } else {
                "$recipients on the list. More can be added in Settings."
            },
        )
        Spacer(Modifier.height(20.dp))
        OutlinedTextField(
            value = number,
            onValueChange = { number = it.filter { ch -> ch.isDigit() || ch == '+' }.take(20) },
            label = { Text("Phone number") },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
            modifier = Modifier.fillMaxWidth(),
        )
        Spacer(Modifier.height(12.dp))
        OutlinedButton(
            onClick = {
                val entered = number.trim()
                // Asked here, at the step that makes it necessary, rather than at three in the
                // morning when the first late text is trying to go out.
                smsAsk.ensure { onAdd(entered) }
                number = ""
            },
            enabled = number.trim().length >= 7,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Add this number") }
    }
}

/** Only what is missing, so a run that went well never reaches this step at all. */
@Composable
private fun PermissionsStep(
    stepIndex: Int,
    stepCount: Int,
    gaps: List<PermissionWatch.Gap>,
    context: Context,
    onNext: () -> Unit,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
) {
    val notificationsAsk = rememberPermissionAsk(Manifest.permission.POST_NOTIFICATIONS)
    val smsAsk = rememberPermissionAsk(Manifest.permission.SEND_SMS)

    WizardFrame(
        stepIndex = stepIndex,
        stepCount = stepCount,
        primaryLabel = "Next",
        onPrimary = onNext,
        onBack = onBack,
    ) {
        Text("Still missing", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(14.dp))
        Caption("Each of these stops something working. What breaks is written underneath.")

        gaps.forEach { gap ->
            Spacer(Modifier.height(16.dp))
            SectionCard(gap.title) {
                Caption(gap.consequence)
                Spacer(Modifier.height(12.dp))
                OutlinedButton(
                    onClick = {
                        // A runtime prompt where Android offers one; the settings page only
                        // for the grants that have no prompt.
                        when (gap.kind) {
                            PermissionWatch.Kind.NOTIFICATIONS ->
                                notificationsAsk.ensure(onRefresh)

                            PermissionWatch.Kind.SMS -> smsAsk.ensure(onRefresh)
                            else -> {
                                val intent = gap.settingsIntent
                                    ?: PermissionWatch.appSettings(context)
                                runCatching { context.startActivity(intent) }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(gap.actionLabel) }
            }
        }

        Spacer(Modifier.height(16.dp))
        SectionCard("Battery") {
            Caption("Exempting Dosed keeps a 6 a.m. alarm alive on a phone that kills apps.")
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
    }
}

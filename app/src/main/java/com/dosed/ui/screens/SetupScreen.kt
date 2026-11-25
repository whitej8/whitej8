package com.dosed.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.dosed.DosedApp
import com.dosed.ui.common.DosedScreen

/**
 * One continuous wizard.
 *
 * Every step runs inside setup rather than sending the person out to another screen and
 * expecting them back: that round trip is what made rotation restart the flow. The step lives in
 * saved state, so the phone rotating with screen position does not start it again (SPEC.md
 * section 14).
 *
 * **No step exists only to be acknowledged.** There is no welcome screen and no "setup complete"
 * screen: a step earns its place by asking for something or showing something that has to be
 * read.
 */
@Composable
fun SetupScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    var step by rememberSaveable { mutableIntStateOf(0) }
    val steps = Step.entries
    val current = steps[step.coerceIn(steps.indices)]

    val back: () -> Unit = { if (step == 0) onBack() else step-- }
    val next: () -> Unit = { if (step < steps.lastIndex) step++ else onBack() }

    when (current) {
        Step.MEDICINES -> ImportScreen(onBack = back, onDone = next)

        Step.DOSE_TIMES -> DosesScreen(onBack = back, onContinue = next)

        Step.REFERENCE_PHOTOS -> com.dosed.ui.screens.ReferenceWizardScreen(
            onBack = back,
            onContinue = next,
        )

        Step.CAREGIVER -> CaregiverStep(onBack = back, onNext = next, onOpen = onOpen)

        Step.HOME -> HomeStep(onBack = back, onNext = next, onOpen = onOpen)

        Step.PERMISSIONS -> PermissionsStep(onBack = back, onNext = next)
    }
}

private enum class Step {
    MEDICINES,
    DOSE_TIMES,
    REFERENCE_PHOTOS,
    CAREGIVER,
    HOME,
    PERMISSIONS,
}

@Composable
private fun CaregiverStep(onBack: () -> Unit, onNext: () -> Unit, onOpen: (String) -> Unit) {
    DosedScreen(title = "Who should be told", onBack = onBack) {
        Text(
            text = "When a dose is missed, or cleared without a passing check, one person gets " +
                "a text. They can then fix whatever is actually going wrong.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = { onOpen(com.dosed.ui.Destinations.SETTINGS) },
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Set the name and number") }
        TextButton(onClick = onNext) { Text("Later") }
    }
}

@Composable
private fun HomeStep(onBack: () -> Unit, onNext: () -> Unit, onOpen: (String) -> Unit) {
    DosedScreen(title = "Holding a dose until you are home", onBack = onBack) {
        Text(
            text = "If you are out when a dose is due, Dosed can hold the alarm and sound it " +
                "again when you get back on your own Wi-Fi. No location is read or kept.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = { onOpen(com.dosed.ui.Destinations.HOME) },
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Set home") }
        TextButton(onClick = onNext) { Text("Skip this") }
    }
}

/**
 * The final sweep: anything still missing, asked for here rather than as a block of switches up
 * front. Each one says what it is for, because a permission nobody understands is one that gets
 * refused.
 */
@Composable
private fun PermissionsStep(onBack: () -> Unit, onNext: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as DosedApp
    var refresh by rememberSaveable { mutableIntStateOf(0) }

    val ask = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { refresh++ }

    @Suppress("UNUSED_EXPRESSION")
    refresh

    val wanted = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            add(
                Wanted(
                    Manifest.permission.POST_NOTIFICATIONS,
                    "Show the dose alarm",
                    "Without it nothing reminds you of anything.",
                ),
            )
        }
        add(
            Wanted(
                Manifest.permission.CAMERA,
                "Photograph the dose",
                "The check needs a picture of the pills.",
            ),
        )
        add(
            Wanted(
                Manifest.permission.SEND_SMS,
                "Text your caregiver",
                "A text that cannot be sent is silence, and silence looks like a dose taken " +
                    "on time.",
            ),
        )
        add(
            Wanted(
                Manifest.permission.ACCESS_FINE_LOCATION,
                "Tell when you are home",
                "Android gates the name of the Wi-Fi network behind this. No location is kept.",
            ),
        )
    }

    val missing = wanted.filter {
        ContextCompat.checkSelfPermission(context, it.permission) != PackageManager.PERMISSION_GRANTED
    }

    DosedScreen(title = "Anything still missing", onBack = onBack) {
        if (missing.isEmpty()) {
            Text(
                text = "Everything Dosed needs has been allowed.",
                style = MaterialTheme.typography.bodyLarge,
            )
        } else {
            missing.forEach { wanted ->
                HorizontalDivider()
                Column(Modifier.fillMaxWidth().padding(vertical = 12.dp)) {
                    Text(wanted.title, style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = wanted.why,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = { ask.launch(missing.map { it.permission }.toTypedArray()) },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Allow these") }
            TextButton(
                onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
                                .setData(android.net.Uri.parse("package:${app.packageName}")),
                        )
                    }
                },
            ) { Text("Open app settings") }
        }

        Spacer(Modifier.height(16.dp))
        Button(
            onClick = onNext,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Get Dosed") }
        Spacer(Modifier.height(24.dp))
    }
}

private data class Wanted(val permission: String, val title: String, val why: String)

/**
 * The banners that catch a permission revoked later. They stay on Today rather than only in
 * setup, because a permission can go away long after anyone looks at a wizard.
 */
@Composable
fun PermissionBanners(onFix: (Array<String>) -> Unit) {
    val context = LocalContext.current
    val missing = buildList {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            add(Manifest.permission.POST_NOTIFICATIONS to "Dosed cannot show the dose alarm.")
        }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            add(Manifest.permission.SEND_SMS to "Dosed cannot text your caregiver.")
        }
    }
    if (missing.isEmpty()) return

    missing.forEach { (permission, message) ->
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.weight(1f),
            )
            OutlinedButton(onClick = { onFix(arrayOf(permission)) }) { Text("Fix") }
        }
    }
}

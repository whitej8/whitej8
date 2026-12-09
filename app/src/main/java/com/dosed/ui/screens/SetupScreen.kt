package com.dosed.ui.screens

import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import com.dosed.R
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.dosed.DosedApp
import com.dosed.data.settings.SettingsStore
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.launch
import androidx.compose.ui.text.input.KeyboardType
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dosed.ui.Destinations
import com.dosed.ui.common.DosedScreen
import com.dosed.ui.common.GrantPermissions
import androidx.compose.material3.LocalContentColor
import com.dosed.ui.common.PrimaryButton
import com.dosed.ui.common.PrimaryButtonContent
import com.dosed.ui.common.SevenSegmentText
import com.dosed.ui.common.isSevenSegmentable
import com.dosed.ui.common.QuietCard
import com.dosed.ui.common.SectionLabel
import com.dosed.ui.common.appViewModelFactory

/**
 * One continuous wizard.
 *
 * Every step runs inside setup rather than sending the person out to another screen and
 * expecting them back: that round trip is what made rotation restart the flow.
 *
 * **Where it had got to is written down**, by name, and setup opens there. Saved instance state
 * covers a rotation and nothing else, so a new build over the top kept every medicine and every
 * dose time and still reopened at the permissions screen, leaving the way back to where they
 * were as tapping forward through screens already filled in (user, 2026-12-07). It is cleared
 * when setup is finished, so coming back to it later starts at the beginning
 * (SPEC.md section 14).
 *
 * **No step exists only to be acknowledged.** There is no welcome screen and no "setup complete"
 * screen: a step earns its place by asking for something or showing something that has to be
 * read.
 */
@Composable
fun SetupScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as DosedApp
    val scope = rememberCoroutineScope()
    val steps = Step.entries

    // Off the disk before anything is drawn, so the first screen is the right screen rather
    // than the first screen replaced a moment later.
    val saved by produceState(initialValue = -1) {
        val name = app.settings.current().setupStep
        value = steps.indexOfFirst { it.name == name }.coerceAtLeast(0)
    }
    if (saved < 0) return

    var step by rememberSaveable(saved) { mutableIntStateOf(saved) }
    val current = steps[step.coerceIn(steps.indices)]

    // Written on arrival at each step rather than on the way out of one, so it is right even
    // when setup is left by the home button or the process is killed behind the camera.
    LaunchedEffect(current) {
        app.settings.setText(SettingsStore.TextSetting.SETUP_STEP, current.name)
    }

    val back: () -> Unit = { if (step == 0) onBack() else step-- }
    val next: () -> Unit = {
        if (step < steps.lastIndex) {
            step++
        } else {
            // Finished, so there is nowhere to resume: setup opens at the beginning if it is
            // ever opened again from the menu.
            scope.launch { app.settings.setText(SettingsStore.TextSetting.SETUP_STEP, "") }
            onBack()
        }
    }

    when (current) {
        Step.MEDICINES -> ImportScreen(
            onBack = back,
            onDone = next,
            onTypeOneIn = { onOpen(Destinations.MEDICINE_NEW) },
        )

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

/**
 * Permissions, then the caregiver, then the medicines.
 *
 * Permissions used to be last, three steps after the walkthrough that photographs every pill, so
 * on a fresh install the camera was guaranteed to be denied when that screen asked for it and the
 * app died on the spot. Nothing else in setup works without them either: no alarm without
 * notifications, no caregiver text without SMS (user, 2026-12-03).
 *
 * **The caregiver is asked for second, before the medicines** (user, 2026-12-04). It used to be
 * fifth, after the walkthrough that photographs every pill, which is the longest step in setup by
 * a distance. Somebody who stopped partway had an app that alarmed and checked and told nobody,
 * and the caregiver is the only thing that turns a missed dose into somebody finding out. It is
 * two fields, and it is now behind nothing but the permissions it needs.
 */
private enum class Step {
    PERMISSIONS,
    CAREGIVER,
    MEDICINES,
    DOSE_TIMES,
    REFERENCE_PHOTOS,
    HOME,
}

/**
 * The caregiver, asked for here and saved here.
 *
 * It used to send the person to Settings to type it in, which is exactly the round trip the
 * wizard exists to avoid: they landed on a screen of twenty other numbers with no way back into
 * the flow (SPEC.md section 14).
 *
 * **Two cards, because two people.** The name on the messages and the caregiver's own name are
 * both "a name" in a flat column of fields, and the step read as though it were asking twice
 * about the same person, which is why the name was pulled out of it altogether (user,
 * 2026-12-04, 2026-12-05). A card each, headed "You" and "Your caregiver", says whose details
 * each field wants before either is read.
 *
 * **It asks for the person's own name again** (user, 2026-12-05). It was dropped as one more
 * field to answer before the app had done anything (user, 2026-12-04), and what that left in
 * somebody else's inbox was "Your person: 9:00 AM dose missed". A caregiver may be looking after
 * more than one person, and a text that cannot say which one is a text they cannot act on. It is
 * asked on this step because this is the step that decides whether any text is ever sent: skip
 * the caregiver and the name is never wanted.
 */
@Composable
private fun CaregiverStep(onBack: () -> Unit, onNext: () -> Unit, onOpen: (String) -> Unit) {
    val app = LocalContext.current.applicationContext as DosedApp
    val model: SettingsViewModel =
        viewModel(factory = appViewModelFactory(app) { SettingsViewModel(it) })
    val caregiver by model.caregiver.collectAsState()

    var name by rememberSaveable(caregiver?.id) { mutableStateOf(caregiver?.name.orEmpty()) }
    var number by rememberSaveable(caregiver?.id) {
        mutableStateOf(caregiver?.mobileNumber.orEmpty())
    }

    // Whatever is already on record, so somebody coming back through setup is not asked twice.
    val settings by model.settings.collectAsState()
    var yours by rememberSaveable { mutableStateOf<String?>(null) }
    val yourName = yours ?: settings.nameOnMessages

    DosedScreen(title = "Caregiver", onBack = onBack) {
        Text(
            text = "When a dose is missed, or cleared without a passing check, your caregiver " +
                "gets a text.",
            style = MaterialTheme.typography.bodyLarge,
        )

        QuietCard {
            SectionLabel("You")
            OutlinedTextField(
                value = yourName,
                onValueChange = { yours = it },
                label = { Text("Your name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Text(
                text = "Every text leads with this, so a caregiver looking after more than one " +
                    "person knows whose dose it is: \"Marita: 9:00 AM dose missed\".",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        QuietCard {
            SectionLabel("Your caregiver")
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Caregiver's name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = number,
                onValueChange = { number = it },
                label = { Text("Caregiver's mobile number") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                modifier = Modifier.fillMaxWidth(),
            )
        }

        PrimaryButton(
            label = "Next",
            enabled = name.isNotBlank() && number.isNotBlank() && yourName.isNotBlank(),
        ) {
            model.saveCaregiver(name, number)
            model.setText(SettingsStore.TextSetting.NAME_ON_MESSAGES, yourName.trim())
            onNext()
        }
        TextButton(onClick = onNext) { Text("Nobody, for now") }
    }
}

/** The home screen itself, inside the wizard, for the same reason as the caregiver step. */
@Composable
private fun HomeStep(onBack: () -> Unit, onNext: () -> Unit, onOpen: (String) -> Unit) {
    HomePlaceScreen(onBack = onBack, onContinue = onNext)
}

/**
 * The first screen of the app: the icon, what it is for, and one button.
 *
 * Three things and nothing else. It used to open the dialogs by itself, then report every refusal
 * in a column of banners, and explain in a line that it was doing so. All of that was text to
 * read before the app had done anything, and somebody who needs this app may have trouble with
 * text they do not need (user, 2026-12-04). The permissions are required, so the single button
 * asks for them and asks again until they are there.
 *
 * The lock-screen alarm and the exact-alarm grant are special access rather than runtime
 * permissions, so no dialog can ask for them and they are not in the way of the medicines. Today
 * reports them, with the system page that grants each one (ui/common/Permissions.kt).
 */
@Composable
private fun PermissionsStep(onBack: () -> Unit, onNext: () -> Unit) {
    DosedScreen(title = "DOSED", onBack = onBack) {
        // The icon first, so the name in the system's dialog ("Allow DOSED bc007 to...") belongs
        // to something already on screen (user, 2026-12-03). It is drawn on its own indigo,
        // because the foreground is cream and would be invisible on the page.
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
            Surface(
                color = Color(0xFF343B8C),
                shape = RoundedCornerShape(26.dp),
                modifier = Modifier.size(112.dp),
            ) {
                Image(
                    painter = painterResource(R.mipmap.ic_launcher_fg),
                    contentDescription = null,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            text = "DOSED is an AI enabled medication reminder. It uses your phone's camera " +
                "to verify you have dosed correctly. To do that it needs permission to use a " +
                "few of your phone's features.",
            style = MaterialTheme.typography.bodyLarge,
        )
        // Said plainly and at full weight, not as a footnote: somebody whose medication list
        // must not be readable needs to know that before they type it in (user, 2026-12-04).
        Text(
            text = "DOSED is not a secure app and does not comply with HIPAA. If you feel your " +
                "medication list should be secured, do not use DOSED.",
            style = MaterialTheme.typography.bodyLarge,
        )
        // The text size is not set here any more. It was a slider at the foot of this screen,
        // which is one more control to find and work before the app has done anything; pinching
        // the screen sets it instead, anywhere in the app, the way every other phone app does
        // it (user, 2026-12-09). MainActivity holds that gesture, so there is nothing here.
        Spacer(Modifier.height(20.dp))

        GrantPermissions(
            onGranted = onNext,
            askLabel = "Get DOSED",
            button = { label, click ->
                PrimaryButtonContent(onClick = click) {
                    // In the icon's own lettering, which is a seven-segment display and so is
                    // drawn rather than set in a typeface (user, 2026-12-07). It spells dOSEd,
                    // because that is what the word looks like on a real readout and what the
                    // icon has always shown. A size that fits a button, not a headline.
                    if (isSevenSegmentable(label)) {
                        SevenSegmentText(
                            text = label,
                            height = 26.dp,
                            color = LocalContentColor.current,
                        )
                    } else {
                        // "Open Settings" has letters no display can light. It stays written.
                        Text(label, style = MaterialTheme.typography.titleMedium)
                    }
                }
            },
        )
    }
}

/**
 * The permission banners live in ui/common now, so the same report and the same fix appear on
 * Today and here rather than two of each (see ui/common/Permissions.kt).
 */

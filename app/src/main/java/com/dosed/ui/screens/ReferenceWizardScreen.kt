package com.dosed.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dosed.DosedApp
import com.dosed.ui.common.CameraRefusedBanner
import com.dosed.ui.common.DosedScreen
import com.dosed.ui.camera.ReferenceCamera
import com.dosed.ui.common.SizeReferencePicker
import com.dosed.ui.common.rememberCameraGrant
import com.dosed.ui.common.appViewModelFactory

/**
 * One medicine at a time, with a success step and an automatic advance to the next.
 *
 * The wording changes with the form, because not every medicine is a pill, and the button names
 * the job rather than the mechanism (SPEC.md section 9).
 */
@Composable
fun ReferenceWizardScreen(onBack: () -> Unit, onContinue: (() -> Unit)? = null) {
    val app = LocalContext.current.applicationContext as DosedApp
    val model: ReferenceWizardViewModel =
        viewModel(factory = appViewModelFactory(app) { ReferenceWizardViewModel(it) })
    val state by model.state.collectAsState()

    // The app's own camera, not the phone's: no shutter, no flash, and a measurement off the
    // card in the frame (user, 2026-12-04). The permission is still asked for first, because
    // opening a preview without it shows black rather than failing.
    var capturing by remember { mutableStateOf(false) }
    val camera = rememberCameraGrant { capturing = true }

    val asking = state as? ReferenceWizardViewModel.State.Asking
    val chosen = asking?.step?.reference
    if (capturing && asking != null && chosen != null) {
        val step = asking.step
        ReferenceCamera(
            instruction = "${step.name} ${step.strength}".trim(),
            target = model.photoFile(step),
            onTaken = { measured ->
                capturing = false
                model.took(step, widthMm = measured.widthMm, lengthMm = measured.lengthMm)
            },
            onCancel = {
                capturing = false
                model.cancelled(step)
            },
            reference = chosen,
        )
        return
    }

    when (val current = state) {
        is ReferenceWizardViewModel.State.Why -> DosedScreen(
            title = "Photos of pills",
            onBack = onBack,
        ) {
            // What the screen is for, in one line. It used to open with how the matching works,
            // which is the app's business and not the reader's (user, 2026-12-04).
            Text(
                text = "I need a reference image of each pill, so I can verify you DOSED " +
                    "correctly.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = "Fetch these before you start:",
                style = MaterialTheme.typography.bodyLarge,
            )
            current.medicines.forEach { name ->
                Text("•  $name", style = MaterialTheme.typography.bodyLarge)
            }
            // In the same list as the medicines, and in the same type. It was two
            // paragraphs below the list, which several medicines pushed off the bottom of the
            // screen, and the button then asked only about the medicines (user, 2026-12-04).
            // What it is for is in the brackets; where to put it is on the capture screen.
            Text(
                "•  For size reference only, a magnetic stripe card (or similar) or a US " +
                    "quarter, dime, nickel or penny",
                style = MaterialTheme.typography.bodyLarge,
            )
            // Somebody is being asked to put a bank card under a camera, which is a thing people
            // are rightly careful about. Say what happens to it before they have to wonder
            // (user, 2026-12-04): a long edge is measured, and that is the whole of it.
            Text(
                "Any card will do, even an expired one. I measure its long edge and nothing " +
                    "else: no number is read, nothing is stored, and it is never charged.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = model::begin,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                // "Next", because the sentence above it already says what to fetch and the
                // screen after this one is where anything is decided (user, 2026-12-05).
            ) { Text("Next") }
        }

        ReferenceWizardViewModel.State.Loading ->
            DosedScreen(title = "Set up the check", onBack = onBack) {
                Spacer(Modifier.height(24.dp))
                CircularProgressIndicator()
            }

        is ReferenceWizardViewModel.State.Asking -> DosedScreen(
            title = "${current.step.name} ${current.step.strength}".trim(),
            onBack = onBack,
        ) {
            Text(
                text = current.step.instruction,
                style = MaterialTheme.typography.headlineSmall,
            )
            // Quieter than the suggestion above it, and still on the screen: somebody with one
            // pill left in the bottle has to be able to see that one pill is fine.
            current.step.alternative?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            current.step.because?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
            Spacer(Modifier.height(8.dp))
            // Asked here, on the screen that opens the camera, rather than on the one before it
            // (user, 2026-12-05). The previous screen is about fetching the bottles and says a
            // card or coin is among them; this is where what they actually picked up is named,
            // because it is the answer the camera goes looking for. Carried to the next medicine
            // rather than asked again, and still shown there so it can be changed.
            SizeReferencePicker(
                selected = current.step.reference,
                onPick = model::choose,
            )
            Spacer(Modifier.height(8.dp))
            if (camera.refused) CameraRefusedBanner()
            Button(
                onClick = { if (camera.granted) capturing = true else camera.request() },
                enabled = current.step.reference != null,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                // It says both halves of what the tap does: the answer above is kept and
                // the camera opens on it (user, 2026-12-05).
            ) { Text("Continue and Open Camera") }
        }

        ReferenceWizardViewModel.State.Finished -> DosedScreen(
            title = "Ready",
            onBack = onBack,
        ) {
            Text(
                text = "Every medicine in a dose has what the camera needs.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onContinue ?: onBack,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Done") }
        }
    }
}

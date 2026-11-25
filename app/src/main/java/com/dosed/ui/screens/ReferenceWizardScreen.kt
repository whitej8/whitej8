package com.dosed.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dosed.DosedApp
import com.dosed.ui.common.DosedScreen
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

    val asking = state as? ReferenceWizardViewModel.State.Asking
    val takePhoto = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { taken ->
        val step = asking?.step ?: return@rememberLauncherForActivityResult
        if (taken) model.took(step) else model.cancelled(step)
    }

    when (val current = state) {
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
            Text(
                text = "This is the photo the camera compares against at dose time.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { takePhoto.launch(model.photoUri(current.step)) },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Take the photo") }
            TextButton(onClick = { model.notPhotographable(current.step) }) {
                Text("This one cannot be photographed")
            }
        }

        is ReferenceWizardViewModel.State.Took -> DosedScreen(
            title = "${current.step.name} ${current.step.strength}".trim(),
            onBack = onBack,
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.fillMaxWidth().height(140.dp),
                ) {
                    Spacer(Modifier.height(28.dp))
                    Icon(
                        Icons.Outlined.Check,
                        contentDescription = null,
                        modifier = Modifier.size(44.dp),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                    Text(
                        text = "Got it",
                        style = MaterialTheme.typography.headlineSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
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

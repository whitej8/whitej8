package com.dosed.ui.screens

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dosed.DosedApp
import com.dosed.ui.common.CameraRefusedBanner
import com.dosed.ui.common.DosedScreen
import com.dosed.ui.common.rememberCameraCapture
import com.dosed.ui.common.appViewModelFactory
import java.io.File

/**
 * Import: pick the file, and the dose times open on what was read.
 *
 * **Nothing is reviewed in between.** Everything found is saved and the next screen shows it in
 * its dose-time groups, where a name, a count, a time, or a medicine that should not be there at
 * all is corrected in the place that shows what the day actually looks like (user, 2026-12-02).
 *
 * @param onDone where the dose times are. The import is finished when this is called.
 * @param onTypeOneIn the one-medicine screen, for when there is no file and no bottle to hand.
 */
@Composable
fun ImportScreen(onBack: () -> Unit, onDone: () -> Unit, onTypeOneIn: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as DosedApp
    val model: ImportViewModel =
        viewModel(factory = appViewModelFactory(app) { ImportViewModel(it) })
    val state by model.state.collectAsState()

    val pickDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(model::readDocument) }

    var pendingLabel by remember { mutableStateOf<Uri?>(null) }
    val camera = rememberCameraCapture { taken ->
        if (taken) pendingLabel?.let(model::readLabel)
    }

    fun photographBottle() {
        val uri = newLabelPhotoUri(context)
        pendingLabel = uri
        camera.launch(uri)
    }

    LaunchedEffect(state) {
        if (state is ImportViewModel.State.Saved) {
            onDone()
            model.done()
        }
    }

    when (val current = state) {
        ImportViewModel.State.Start -> StartStep(
            cameraRefused = camera.refused,
            onBack = onBack,
            onPickDocument = { pickDocument.launch(DOCUMENT_TYPES) },
            onPhotographBottle = ::photographBottle,
            onTypeOneIn = onTypeOneIn,
        )

        ImportViewModel.State.Working -> DosedScreen(title = "Reading it", onBack = onBack) {
            Spacer(Modifier.height(24.dp))
            CircularProgressIndicator()
        }

        ImportViewModel.State.NoMedicationList -> DosedScreen(
            title = "No medication list in that file",
            onBack = onBack,
        ) {
            Text(
                text = "That file has no medication list in it to read. The rest of a health " +
                    "summary has drug names in it too, in allergies and in lab results, so " +
                    "reading it would invent medicines that were never prescribed.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = ::photographBottle,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Photograph a bottle label") }
            OutlinedButton(
                onClick = { pickDocument.launch(DOCUMENT_TYPES) },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Select Prescriptions File") }
            TextButton(onClick = onTypeOneIn) { Text("Enter Manually") }
        }

        is ImportViewModel.State.Problem -> DosedScreen(
            title = "That did not work",
            onBack = onBack,
        ) {
            Text(current.message, style = MaterialTheme.typography.bodyLarge)
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = { pickDocument.launch(DOCUMENT_TYPES) },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Select Prescriptions File") }
            OutlinedButton(
                onClick = ::photographBottle,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Photograph a bottle label") }
            TextButton(onClick = onTypeOneIn) { Text("Enter Manually") }
        }

        ImportViewModel.State.Saved -> Unit
    }
}

/**
 * Step one of setup, and the one place more than one way in is shown, because the fallbacks have
 * to be discoverable. The picker does not open by itself: landing in a system file dialog with no
 * idea why is worse than a sentence of context (SPEC.md section 14).
 */
@Composable
private fun StartStep(
    cameraRefused: Boolean,
    onBack: () -> Unit,
    onPickDocument: () -> Unit,
    onPhotographBottle: () -> Unit,
    onTypeOneIn: () -> Unit,
) {
    DosedScreen(title = "Add your medications", onBack = onBack) {
        Text(
            text = "Export your medication list from your health provider, then pick the file " +
                "here. Everything in it is read in one go, and the dose times open on it in " +
                "groups for you to put right.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(10.dp))
        if (cameraRefused) CameraRefusedBanner()
        Button(
            onClick = onPickDocument,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Select Prescriptions File") }
        OutlinedButton(
            onClick = onPhotographBottle,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Photograph a bottle label") }
        TextButton(onClick = onTypeOneIn) { Text("Enter Manually") }
    }
}

private val DOCUMENT_TYPES = arrayOf("application/pdf", "text/plain", "text/*")

/**
 * A file in the cache for the system camera to write the label photograph into. It is read once
 * by the text recogniser and never kept: the only images this app keeps are reference photos and
 * an override's dose photo.
 */
private fun newLabelPhotoUri(context: Context): Uri {
    val folder = File(context.cacheDir, "shared").apply { mkdirs() }
    val file = File(folder, "label-${System.currentTimeMillis()}.jpg")
    return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
}

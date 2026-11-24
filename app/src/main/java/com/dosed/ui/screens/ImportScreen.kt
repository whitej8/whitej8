package com.dosed.ui.screens

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dosed.DosedApp
import com.dosed.ui.common.DosedScreen
import com.dosed.ui.common.appViewModelFactory
import java.io.File

/**
 * Import, and the review that follows it.
 *
 * Everything found is imported and every row is editable, because a name and a strength out of
 * context are not something anyone can usefully judge. What a row is checked against is the line
 * it came from, shown beneath it and never editable: the only error this screen exists to catch
 * is a parse error, where the line said one thing and the app read another (SPEC.md section 7).
 */
@Composable
fun ImportScreen(onBack: () -> Unit, onDone: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as DosedApp
    val model: ImportViewModel =
        viewModel(factory = appViewModelFactory(app) { ImportViewModel(it) })
    val state by model.state.collectAsState()

    val pickDocument = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(model::readDocument) }

    var pendingLabel by remember { mutableStateOf<Uri?>(null) }
    val photographLabel = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { taken -> if (taken) pendingLabel?.let(model::readLabel) }

    fun photographBottle() {
        val uri = newLabelPhotoUri(context)
        pendingLabel = uri
        photographLabel.launch(uri)
    }

    LaunchedEffect(state) {
        if (state is ImportViewModel.State.Saved) onDone()
    }

    when (val current = state) {
        ImportViewModel.State.Start -> StartStep(
            onBack = onBack,
            onPickDocument = { pickDocument.launch(DOCUMENT_TYPES) },
            onPhotographBottle = ::photographBottle,
            onTypeOneIn = model::addByHand,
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
            ) { Text("Try another file") }
            TextButton(onClick = model::addByHand) { Text("Type one in") }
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
            ) { Text("Pick another file") }
            OutlinedButton(
                onClick = ::photographBottle,
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Photograph a bottle label") }
            TextButton(onClick = model::addByHand) { Text("Type one in") }
        }

        is ImportViewModel.State.Review -> ReviewStep(
            state = current,
            onBack = onBack,
            model = model,
        )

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
    onBack: () -> Unit,
    onPickDocument: () -> Unit,
    onPhotographBottle: () -> Unit,
    onTypeOneIn: () -> Unit,
) {
    DosedScreen(title = "Add your medications", onBack = onBack) {
        Text(
            text = "Export your medication list from your health provider, then pick the file " +
                "here. Everything in it is read in one go, and you check it against the lines " +
                "it came from on the next screen.",
            style = MaterialTheme.typography.bodyLarge,
        )
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onPickDocument,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Pick the file") }
        OutlinedButton(
            onClick = onPhotographBottle,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Photograph a bottle label") }
        TextButton(onClick = onTypeOneIn) { Text("Type one in") }
    }
}

@Composable
private fun ReviewStep(
    state: ImportViewModel.State.Review,
    onBack: () -> Unit,
    model: ImportViewModel,
) {
    val named = state.rows.count { it.name.isNotBlank() }
    DosedScreen(
        title = if (named == 1) "1 medication found" else "$named medications found",
        onBack = onBack,
    ) {
        if (state.source.isNotBlank()) {
            Text(
                text = state.source,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        state.warnings.forEach { warning ->
            Text(
                text = warning,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        state.rows.forEach { row ->
            HorizontalDivider()
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        PlainField(
                            value = row.name,
                            onValueChange = { model.setName(row.key, it) },
                            placeholder = "Medicine",
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(10.dp))
                        PlainField(
                            value = row.strength,
                            onValueChange = { model.setStrength(row.key, it) },
                            placeholder = "Strength",
                            modifier = Modifier.width(104.dp),
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    // Character for character, and not editable: this is what the row above is
                    // checked against.
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = MaterialTheme.shapes.small,
                    ) {
                        Text(
                            text = row.sourceLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        )
                    }
                    if (row.note != null) {
                        Text(
                            text = row.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (row.lookHarder) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                }
                IconButton(
                    onClick = { model.delete(row.key) },
                    modifier = Modifier.size(44.dp),
                ) {
                    Icon(
                        Icons.Outlined.Delete,
                        contentDescription = "Delete ${row.name.ifBlank { "this row" }}",
                    )
                }
            }
        }
        HorizontalDivider()

        TextButton(onClick = model::addByHand) { Text("Add one by hand") }

        Spacer(Modifier.height(4.dp))
        Button(
            onClick = model::save,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Save these medicines") }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun PlainField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyLarge.copy(
                color = MaterialTheme.colorScheme.onSurface,
            ),
            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
            modifier = Modifier.fillMaxWidth().padding(bottom = 4.dp),
            decorationBox = { field ->
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                field()
            },
        )
        HorizontalDivider()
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

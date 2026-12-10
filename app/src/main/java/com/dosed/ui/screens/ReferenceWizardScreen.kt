package com.dosed.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.dosed.DosedApp
import com.dosed.domain.ReferenceFace
import com.dosed.ui.camera.Measured
import com.dosed.ui.camera.ReferenceCamera
import com.dosed.ui.camera.decodeDownsampled
import com.dosed.ui.common.CameraRefusedBanner
import com.dosed.ui.common.DosedScreen
import com.dosed.ui.common.appViewModelFactory
import com.dosed.ui.common.rememberCameraGrant
import java.io.File

/**
 * One medicine at a time, with a confirmation step and an advance to the next.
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

    // The app's own camera, not the phone's: three boxes drawn on the preview, no shutter, and
    // the scale taken from the card's box rather than measured out of the picture (user,
    // 2026-12-08). The permission is still asked for first, because opening a preview without
    // it shows black rather than failing.
    var capturing by remember { mutableStateOf(false) }
    val camera = rememberCameraGrant { capturing = true }

    val asking = state as? ReferenceWizardViewModel.State.Asking
    if (capturing && asking != null) {
        val step = asking.step
        ReferenceCamera(
            instruction = step.itemLabel,
            item = step.itemLabel,
            target = model.photoFile(step),
            // Both boxes filled means both faces in the one photograph, cut apart afterwards,
            // so the second face is never asked for. Only on the front step: a photograph of
            // the back is a photograph of the back.
            back = model.backFile(step).takeIf { step.face == ReferenceFace.FRONT },
            onTaken = { measured ->
                capturing = false
                model.took(step, measured)
            },
            onCancel = {
                capturing = false
                model.cancelled(step)
            },
        )
        return
    }

    when (val current = state) {
        is ReferenceWizardViewModel.State.Why -> DosedScreen(
            // Not "pills". A medicine can be a bottle, an inhaler, a patch or a pen, and
            // this screen is the first thing anybody reads (user, 2026-12-07).
            title = "Photos of your medicines",
            onBack = onBack,
        ) {
            // What the screen is for, in one line. It used to open with how the matching works,
            // which is the app's business and not the reader's (user, 2026-12-04).
            Text(
                text = "I need a photo of each medicine so I can recognize it at dose time.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = "We go one medicine at a time. Each screen names the medicine it wants " +
                    "and shows where to lay it out. Only that medicine goes in the photo.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = "Each strength counts separately. 1500 mg and 2000 mg of the same name " +
                    "are two different medicines to me.",
                style = MaterialTheme.typography.bodyLarge,
            )

            // The surface is the one thing the person chooses that the app cannot correct for
            // afterwards, and the one that has sunk every real run so far: a wooden kitchen
            // table has dark grain, light wood and the pills in it, and the grain comes back
            // as pills (user, 2026-12-07). What a surface needs is described rather than
            // listed, because a list of props is something to go shopping for and a
            // description is something to look around the room with (user, 2026-12-08).
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Find a plain surface",
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                text = "I identify a medication by its outline, size and color, so what it " +
                    "sits on has to stay out of the way.",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                text = "What a surface needs",
                style = MaterialTheme.typography.titleSmall,
            )
            listOf(
                "One color, with no pattern or grain.",
                "A matte finish, with no shine or glare.",
                "Darker than the medicine. Most medicines are pale, so dark usually wins.",
                "Flat and level. A tablet lying on a slope photographs smaller than it is.",
            ).forEach { Text("•  $it", style = MaterialTheme.typography.bodyLarge) }

            Spacer(Modifier.height(8.dp))
            Text(
                text = "Fetch these:",
                style = MaterialTheme.typography.bodyLarge,
            )
            // Two of each, because both faces are photographed at once: one goes label up and
            // one label down, in the two boxes the camera draws (user, 2026-12-08).
            Text(
                "•  Two of each medicine, where you can spare them",
                style = MaterialTheme.typography.bodyLarge,
            )
            current.medicines.forEach { name ->
                Text("•  $name", style = MaterialTheme.typography.bodyLarge)
            }
            Text(
                "•  Any card the size of a bank card",
                style = MaterialTheme.typography.bodyLarge,
            )
            Text(
                "•  A plain dark surface to lay them on",
                style = MaterialTheme.typography.bodyLarge,
            )
            // Somebody is being asked to put a bank card under a camera, which is a thing people
            // are rightly careful about. Say what happens to it before they have to wonder
            // (user, 2026-12-04): a box is filled, and that is the whole of it.
            Text(
                "The card goes in a box the camera draws. Filling that box is what tells me " +
                    "how big everything else in the photo is. Any card of the usual shape will " +
                    "do, expired or not. Nothing on it is read or stored. Two of a medicine " +
                    "lets me photograph both of its sides at once; one is fine, and I will ask " +
                    "for the other side afterwards. Lay everything flat and hold the " +
                    "phone flat over it: the ring on the camera screen turns green " +
                    "when it is flat enough. A tilted photo makes a medicine measure " +
                    "smaller than it really is.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(8.dp))
            Button(
                onClick = model::begin,
                modifier = Modifier.fillMaxWidth().height(56.dp),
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
            if (camera.refused) CameraRefusedBanner()
            Button(
                onClick = { if (camera.granted) capturing = true else camera.request() },
                modifier = Modifier.fillMaxWidth().height(56.dp),
            ) { Text("Continue and Open Camera") }
        }

        is ReferenceWizardViewModel.State.Confirming -> Confirmation(
            step = current.step,
            measured = current.measured,
            wantsOtherSide = current.wantsOtherSide,
            front = model.photoFile(current.step),
            back = model.backFile(current.step).takeIf { current.measured.sides >= 2 },
            onBack = onBack,
            onConfirm = { model.confirmed(current) },
            onRetake = {
                model.retake(current.step)
                capturing = true
            },
        )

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

/**
 * What came out of the photograph, before anything is built on it.
 *
 * The measurements are here to be disagreed with. A size that is plainly wrong is obvious to the
 * person holding the tablet and invisible to everybody else, and this is the last moment it can
 * be caught: after this the number decides whether a real dose passes (user, 2026-12-08).
 */
@Composable
private fun Confirmation(
    step: ReferenceWizardViewModel.Step,
    measured: Measured,
    wantsOtherSide: Boolean,
    front: File,
    back: File?,
    onBack: () -> Unit,
    onConfirm: () -> Unit,
    onRetake: () -> Unit,
) {
    DosedScreen(title = "Is this ${step.itemLabel}?", onBack = onBack) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            // Two thumbnails when the photograph held both; otherwise one, named for the side
            // this step was asking for, which is not always the front.
            if (back != null) {
                Face(front, "front", Modifier.weight(1f))
                Face(back, "rear", Modifier.weight(1f))
            } else {
                val side = if (step.face == ReferenceFace.FRONT) "front" else "rear"
                Face(front, side, Modifier.weight(1f))
            }
        }

        Spacer(Modifier.height(4.dp))
        measured.details.forEach { detail ->
            Row(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = detail.label,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f),
                )
                Text(text = detail.value, style = MaterialTheme.typography.bodyLarge)
            }
            HorizontalDivider()
        }

        Spacer(Modifier.height(8.dp))
        if (wantsOtherSide) {
            // Not a failure, and not worded as one. One tablet in the photograph is one tablet
            // the person had, and the photograph is already saved.
            Text(
                text = "I have the front of this one. A pill lands whichever way up it falls, " +
                    "so turn it over and I will take the rear next.",
                style = MaterialTheme.typography.bodyLarge,
            )
        } else {
            Text(
                text = "Front and rear are both on record.",
                style = MaterialTheme.typography.bodyLarge,
            )
        }

        // Two words, and the same two every time (user, 2026-12-09). What happens next is in
        // the sentence above, so the button does not have to carry it as well, and a label that
        // changes with the state is a label that has to be read before it can be pressed.
        Spacer(Modifier.height(8.dp))
        Button(
            onClick = onConfirm,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Confirm") }
        OutlinedButton(
            onClick = onRetake,
            modifier = Modifier.fillMaxWidth().height(56.dp),
        ) { Text("Try Again") }
    }
}

/** One captured face, as it was saved. */
@Composable
private fun Face(file: File, label: String, modifier: Modifier = Modifier) {
    val image: ImageBitmap? = remember(file.absolutePath, file.lastModified()) {
        decodeDownsampled(file)?.asImageBitmap()
    }
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = "The $label photo of ${file.name}",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f),
            )
        }
        Text(
            text = label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp),
        )
    }
}

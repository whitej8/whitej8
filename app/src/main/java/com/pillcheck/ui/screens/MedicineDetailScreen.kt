package com.pillcheck.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.pillcheck.PillCheckApp
import com.pillcheck.domain.DoseSlot
import com.pillcheck.domain.Medication
import com.pillcheck.domain.MissedHandling
import com.pillcheck.ui.common.Caption
import com.pillcheck.ui.common.KeyValueRow
import com.pillcheck.ui.common.PrimaryAction
import com.pillcheck.ui.common.SectionCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URI
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.max

private val SHOWN_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.US)

/**
 * One medicine, with everything the app knows about it in one place.
 *
 * A medicine used to be a name and a strength on a row that opened an edit form. That is enough
 * to schedule it and not nearly enough to check it: what was prescribed, by whom, with what
 * directions, and what the reference photographs actually look like are all things someone
 * standing at a cupboard with a bottle in their hand needs to see. The prescription is folded
 * away rather than absent, because on an ordinary day it is the dose that matters.
 */
@Composable
fun MedicineDetail(
    med: Medication,
    slots: List<DoseSlot>,
    onEdit: () -> Unit,
    onRetakePhotos: () -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val graph = PillCheckApp.graph(context)
    val today = remember { LocalDate.now() }
    var prescriptionOpen by rememberSaveable { mutableStateOf(false) }
    var enlarged by remember { mutableStateOf<String?>(null) }

    val photos by produceState(initialValue = emptyList<String>(), key1 = med.id) {
        value = graph.medications.referenceUris(med.id)
    }

    val inDoses = slots.mapNotNull { slot ->
        val item = slot.items.firstOrNull { it.medId == med.id } ?: return@mapNotNull null
        slot to item.count
    }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp).verticalScroll(rememberScrollState()),
    ) {
        Text(med.name, style = MaterialTheme.typography.headlineLarge)
        if (med.strength.isNotBlank()) {
            Spacer(Modifier.height(4.dp))
            Text(
                med.strength,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(4.dp))
        Caption(
            buildString {
                append(med.type.label)
                if (med.type.countable) append(" · ${med.countOnHand.toInt()} on hand")
                if (med.missedHandling == MissedHandling.ADD_TO_NEXT) {
                    append(" · missed doses carry over")
                }
            },
        )

        if (med.lapsedOn(today)) {
            Spacer(Modifier.height(16.dp))
            SectionCard("This prescription has run out") {
                Caption(
                    "It ended ${med.endsOn?.let(SHOWN_DATE::format)}, so it is no longer part " +
                        "of any dose and no longer reminded about. Clear the end date once it " +
                        "has been renewed.",
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        SectionCard("Taken at") {
            if (inDoses.isEmpty()) {
                Caption("Not part of any dose yet.")
            } else {
                inDoses.forEach { (slot, count) ->
                    KeyValueRow(
                        key = DoseSlot.TIME_FORMAT.format(slot.timeOfDay),
                        value = if (count == 1) "1 pill" else "$count pills",
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        SectionCard("Reference photos") {
            if (photos.isEmpty()) {
                Caption("None yet, so this medicine cannot be checked in a dose.")
            } else {
                Caption("Tap one to see it full size.")
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    photos.forEach { uri ->
                        Thumbnail(uri = uri, onClick = { enlarged = uri })
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onRetakePhotos, modifier = Modifier.fillMaxWidth()) {
                Text(if (photos.isEmpty()) "Take the photos" else "Retake the photos")
            }
        }

        if (med.hasPrescriptionDetail) {
            Spacer(Modifier.height(16.dp))
            TextButton(
                onClick = { prescriptionOpen = !prescriptionOpen },
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (prescriptionOpen) "Hide the prescription" else "Show the prescription") }

            if (prescriptionOpen) {
                SectionCard("As prescribed") {
                    if (med.prescriber.isNotBlank()) {
                        KeyValueRow("Prescribed by", med.prescriber)
                    }
                    med.prescribedOn?.let { KeyValueRow("Written", SHOWN_DATE.format(it)) }
                    med.daySupply?.let { KeyValueRow("Day supply", it.toString()) }
                    med.refills?.let { KeyValueRow("Refills", it.toString()) }
                    med.endsOn?.let { KeyValueRow("Valid until", SHOWN_DATE.format(it)) }
                    if (med.instructions.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text("Directions", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        Text(med.instructions, style = MaterialTheme.typography.bodyLarge)
                    }
                    if (med.sourceLine.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text("As imported", style = MaterialTheme.typography.titleMedium)
                        Spacer(Modifier.height(4.dp))
                        // Verbatim, so it can be read against the bottle character by
                        // character rather than against the tidied-up version of it.
                        Caption(med.sourceLine)
                    }
                }
            }
        }

        Spacer(Modifier.height(24.dp))
        PrimaryAction("Edit this medicine", onClick = onEdit)
        Spacer(Modifier.height(8.dp))
        OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Back") }
        Spacer(Modifier.height(24.dp))
    }

    enlarged?.let { uri ->
        Dialog(onDismissRequest = { enlarged = null }) {
            val full = rememberReferenceBitmap(uri, maxEdge = 1600)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.Black)
                    .clickable { enlarged = null },
                contentAlignment = Alignment.Center,
            ) {
                if (full == null) {
                    Caption("Opening…")
                } else {
                    Image(
                        bitmap = full,
                        contentDescription = "Reference photo of ${med.display}",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun Thumbnail(uri: String, onClick: () -> Unit) {
    val bitmap = rememberReferenceBitmap(uri, maxEdge = 240)
    Box(
        modifier = Modifier
            .size(76.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap != null) {
            Image(
                bitmap = bitmap,
                contentDescription = "Reference photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

/**
 * A reference photo, decoded off the main thread and no larger than it has to be.
 *
 * These are full-resolution camera frames on internal storage, so decoding one at native size
 * to draw it 76dp wide is how a list of nine medicines runs the phone out of memory.
 */
@Composable
private fun rememberReferenceBitmap(uri: String, maxEdge: Int): ImageBitmap? {
    val image by produceState<ImageBitmap?>(initialValue = null, key1 = uri, key2 = maxEdge) {
        value = withContext(Dispatchers.IO) { decodeScaled(uri, maxEdge)?.asImageBitmap() }
    }
    return image
}

private fun decodeScaled(uri: String, maxEdge: Int): Bitmap? = runCatching {
    // Saved as File.toURI().toString(); fall back to treating it as a plain path so a photo
    // written by an older build is still readable.
    val path = runCatching { File(URI(uri)).path }.getOrNull() ?: uri.removePrefix("file:")
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0) return@runCatching null
    var sample = 1
    while (max(bounds.outWidth, bounds.outHeight) / sample > maxEdge) sample *= 2
    BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
}.getOrNull()

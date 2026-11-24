package com.dosed.data.importing

import android.content.Context
import android.net.Uri
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Reads a bottle label with on-device text recognition, so a photographed label goes through the
 * same parser as an imported document (SPEC.md section 7).
 *
 * On device: the recognition model is bundled, nothing is uploaded and no permission is needed for
 * the recognition itself.
 *
 * A label is not a medication list, so what comes back here is handed to `PrescriptionParser`
 * directly rather than to `MedicationListSection`: there is no section to find on a bottle.
 */
class LabelOcr(private val context: Context) {

    sealed interface Outcome {
        data class Text(val value: String) : Outcome

        /** The photograph had no readable text in it. The answer is another photograph. */
        data object NothingRead : Outcome

        data class Unreadable(val reason: String) : Outcome
    }

    suspend fun read(image: Uri): Outcome {
        val input = try {
            InputImage.fromFilePath(context, image)
        } catch (error: Exception) {
            return Outcome.Unreadable("That photograph could not be opened.")
        }

        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            val text = suspendCancellableCoroutine { continuation ->
                recognizer.process(input)
                    .addOnSuccessListener { continuation.resume(it.text) }
                    .addOnFailureListener { continuation.resume(null) }
                continuation.invokeOnCancellation { recognizer.close() }
            }
            when {
                text == null -> Outcome.Unreadable("The label could not be read.")
                text.isBlank() -> Outcome.NothingRead
                else -> Outcome.Text(text)
            }
        } finally {
            recognizer.close()
        }
    }
}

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
        /**
         * @param biggest the tallest line of text in the photograph, or null if there was none.
         *   A tub of magnesium has no strength and no directions, so the parser finds nothing in
         *   it at all; the largest type on a bottle is almost always the product name, so that
         *   line is offered as the name to correct rather than leaving the field empty (user,
         *   2026-12-04).
         */
        data class Text(val value: String, val biggest: String? = null) : Outcome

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
            val read = suspendCancellableCoroutine { continuation ->
                recognizer.process(input)
                    .addOnSuccessListener { continuation.resume(it) }
                    .addOnFailureListener { continuation.resume(null) }
                continuation.invokeOnCancellation { recognizer.close() }
            }
            val text = read?.text
            when {
                text == null -> Outcome.Unreadable("The label could not be read.")
                text.isBlank() -> Outcome.NothingRead
                else -> Outcome.Text(text, biggest = biggestLine(read))
            }
        } finally {
            recognizer.close()
        }
    }

    /**
     * The tallest line in the photograph, measured by the height of its box.
     *
     * Height rather than length: a long line of small print is not a product name, and the name
     * is the thing printed largest. Lines with no box at all are skipped, because a line that
     * cannot be measured cannot be compared.
     */
    private fun biggestLine(text: com.google.mlkit.vision.text.Text): String? = text.textBlocks
        .flatMap { it.lines }
        .mapNotNull { line -> line.boundingBox?.let { it.height() to line.text.trim() } }
        .filter { (_, value) -> value.length >= 3 && value.any(Char::isLetter) }
        .maxByOrNull { (height, _) -> height }
        ?.second
}

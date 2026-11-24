package com.dosed.data.importing

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Gets the text out of a file the user picked.
 *
 * Only text comes out of here. Locating the medication list and parsing it are pure Kotlin
 * (`MedicationListSection`, `PrescriptionParser`), which is what keeps the rules that have to be
 * right testable without a PDF or a phone.
 */
class DocumentText(private val context: Context) {

    sealed interface Outcome {
        data class Text(val value: String) : Outcome

        /**
         * A file with no text layer in it, which a scan or a photographed page is. Worth its own
         * outcome because the answer is the bottle photo, not a retry.
         */
        data object NoTextLayer : Outcome

        data class Unreadable(val reason: String) : Outcome
    }

    suspend fun read(uri: Uri): Outcome = withContext(Dispatchers.IO) {
        // PDFBox-Android needs its resources unpacked before the first load. It is safe to call
        // more than once and cheap after the first.
        runCatching { PDFBoxResourceLoader.init(context) }

        try {
            val stream = context.contentResolver.openInputStream(uri)
                ?: return@withContext Outcome.Unreadable("That file could not be opened.")

            stream.use { input ->
                val head = ByteArray(5)
                val read = input.read(head)
                val isPdf = read == 5 && String(head, Charsets.ISO_8859_1) == "%PDF-"

                // Re-open rather than reset: a content stream is not guaranteed to support marks.
                val text = if (isPdf) {
                    context.contentResolver.openInputStream(uri)?.use { pdf ->
                        PDDocument.load(pdf).use { document ->
                            PDFTextStripper().getText(document)
                        }
                    }
                } else {
                    context.contentResolver.openInputStream(uri)?.use { plain ->
                        plain.readBytes().toString(Charsets.UTF_8)
                    }
                }

                when {
                    text == null -> Outcome.Unreadable("That file could not be opened.")
                    text.isBlank() -> Outcome.NoTextLayer
                    else -> Outcome.Text(text)
                }
            }
        } catch (error: Exception) {
            // A password-protected or damaged PDF, or something that was not a document at all.
            // The message is the person's next move, not the exception's own words.
            Outcome.Unreadable(
                "That file could not be read. If it is a scan or a photograph of a page, " +
                    "photograph a bottle label instead.",
            )
        }
    }
}

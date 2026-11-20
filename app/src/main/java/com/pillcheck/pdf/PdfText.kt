package com.pillcheck.pdf

import android.content.Context
import android.net.Uri
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Pulls the text out of a prescription PDF so [com.pillcheck.domain.PrescriptionParser] can read
 * it. Nothing leaves the phone: PDFBox runs locally and the file is read through the Storage
 * Access Framework, so the app never needs storage permission and only ever sees the one file
 * that was picked.
 *
 * A PDF that is a photograph of a label carries no text layer at all. That comes back as an
 * empty string rather than an error, because it is not a failure of the file -- the parser has
 * its own warning for it, and the honest answer is "type these in" rather than a crash.
 */
object PdfText {

    sealed interface Outcome {
        /** [value] may be blank: a scanned PDF has no text layer. */
        data class Text(val value: String, val pages: Int) : Outcome

        data class Failed(val message: String) : Outcome
    }

    suspend fun extract(context: Context, uri: Uri): Outcome = withContext(Dispatchers.IO) {
        // Loads the font and resource cache PDFBox needs on Android. Cheap after the first call.
        runCatching { PDFBoxResourceLoader.init(context.applicationContext) }

        val stream = runCatching { context.contentResolver.openInputStream(uri) }
            .getOrNull()
            ?: return@withContext Outcome.Failed(
                "That file could not be opened. If it came from another app, save it to the " +
                    "phone first and pick it again.",
            )

        stream.use { input ->
            runCatching {
                PDDocument.load(input).use { document ->
                    if (document.isEncrypted) {
                        return@use Outcome.Failed(
                            "That PDF is password protected. Open it in a PDF app, save an " +
                                "unprotected copy, and pick that instead.",
                        )
                    }
                    Outcome.Text(
                        value = PDFTextStripper().getText(document).orEmpty(),
                        pages = document.numberOfPages,
                    )
                }
            }.getOrElse {
                Outcome.Failed("That file could not be read as a PDF.")
            }
        }
    }
}

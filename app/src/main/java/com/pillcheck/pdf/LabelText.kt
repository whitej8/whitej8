package com.pillcheck.pdf

import android.graphics.Bitmap
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.tasks.await

/**
 * Reads the words off a photograph of a pharmacy label, so a bottle can add a medicine the way
 * a prescription PDF does.
 *
 * The bundled Latin recogniser runs entirely on the phone: a label carries a name, a strength
 * and a dose, and sending that to a server to be read would be a worse trade than typing it in.
 *
 * Lines come back in reading order, which is what [com.pillcheck.domain.PrescriptionParser]
 * expects -- it looks below a drug name for the directions that belong to it.
 */
object LabelText {

    /** The label's text, or null when nothing legible was found. */
    suspend fun read(bitmap: Bitmap): String? {
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            val result = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
            result.textBlocks
                .flatMap { block -> block.lines }
                .joinToString("\n") { it.text }
                .takeIf { it.isNotBlank() }
        } catch (error: Exception) {
            null
        } finally {
            runCatching { recognizer.close() }
        }
    }
}

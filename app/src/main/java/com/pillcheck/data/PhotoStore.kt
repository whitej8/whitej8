package com.pillcheck.data

import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream

/**
 * Dose and reference photos live in app-internal storage and nowhere else: not MediaStore, not
 * a backup (allowBackup is off), never the relay. Dose photos are deleted after the retention
 * window; reference photos stay until the med is re-enrolled.
 */
class PhotoStore(private val context: Context) {

    private val doseDir: File get() = File(context.filesDir, "photos/doses").apply { mkdirs() }
    private val referenceDir: File get() = File(context.filesDir, "photos/refs").apply { mkdirs() }

    fun saveDosePhoto(bitmap: Bitmap, eventId: String): String =
        write(File(doseDir, "${eventId.sanitized()}-${System.currentTimeMillis()}.jpg"), bitmap)

    fun saveReferencePhoto(bitmap: Bitmap, medId: String): String =
        write(File(referenceDir, "${medId.sanitized()}-${System.currentTimeMillis()}.jpg"), bitmap)

    fun deleteReferencePhotos(medId: String) {
        referenceDir.listFiles()
            ?.filter { it.name.startsWith(medId.sanitized()) }
            ?.forEach { it.delete() }
    }

    private fun write(file: File, bitmap: Bitmap): String {
        FileOutputStream(file).use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 88, out)
        }
        return file.toURI().toString()
    }

    private fun String.sanitized(): String = replace(Regex("[^A-Za-z0-9_-]"), "_")
}

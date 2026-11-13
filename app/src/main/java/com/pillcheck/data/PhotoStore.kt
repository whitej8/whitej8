package com.pillcheck.data

import android.content.Context
import android.graphics.Bitmap
import java.io.File
import java.io.FileOutputStream

/**
 * Only enrollment photos are ever written to disk, and only to app-internal storage: never
 * MediaStore, never a backup (allowBackup is off), never anywhere else.
 *
 * There is deliberately no method here for a dose photo. A dose photo is checked in memory and
 * dropped, so the one way to be sure it is never stored is for the code that could store it not
 * to exist.
 */
class PhotoStore(private val context: Context) {

    private val referenceDir: File
        get() = File(context.filesDir, "photos/refs").apply { mkdirs() }

    fun saveReferencePhoto(bitmap: Bitmap, medId: String): String {
        val file = File(referenceDir, "${medId.sanitized()}-${System.currentTimeMillis()}.jpg")
        FileOutputStream(file).use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 90, out) }
        return file.toURI().toString()
    }

    fun deleteReferencePhotos(medId: String) {
        referenceDir.listFiles()
            ?.filter { it.name.startsWith(medId.sanitized()) }
            ?.forEach { it.delete() }
    }

    private fun String.sanitized(): String = replace(Regex("[^A-Za-z0-9_-]"), "_")
}

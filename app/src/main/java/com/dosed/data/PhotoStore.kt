package com.dosed.data

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import com.dosed.domain.ReferenceFace
import java.io.File

/**
 * Where images live on the phone.
 *
 * Two kinds, and only two. **Reference photographs** are kept for as long as the medicine is: they
 * are what the check matches against. **An override's dose photo** is written on one path only,
 * from Taken anyway, and deleted at its retention. A dose that passes writes nothing at all
 * (SPEC.md sections 4 and 12).
 */
class PhotoStore(private val context: Context) {

    private val references: File
        get() = File(context.filesDir, "references").apply { mkdirs() }

    /**
     * @param shape which shape of this medicine, 0 for the only one.
     *
     * Shape 0 keeps the name it always had, with no shape in it, so every photograph already on
     * the phone is still found by the same path after the upgrade. Only the shapes above it
     * carry a suffix.
     */
    fun referenceFile(medicineId: Long, face: ReferenceFace, shape: Int = 0): File {
        val suffix = if (shape == 0) "" else "-shape$shape"
        return File(references, "medicine-$medicineId-${face.name.lowercase()}$suffix.jpg")
    }

    /** Where the camera writes, which is straight into its final place. */
    fun referenceUri(medicineId: Long, face: ReferenceFace, shape: Int = 0): Uri {
        val file = referenceFile(medicineId, face, shape)
        file.parentFile?.mkdirs()
        return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }

    /** Retaking replaces, so an old photo is gone rather than kept alongside the new one. */
    fun deleteReference(medicineId: Long, face: ReferenceFace, shape: Int = 0) {
        referenceFile(medicineId, face, shape).delete()
    }

    /**
     * Every reference photograph of this medicine, in every shape.
     *
     * The directory is listed rather than the shapes being counted up, because a file left
     * behind by a shape that is no longer in the database would otherwise never be deleted.
     */
    fun deleteReferences(medicineId: Long) {
        ReferenceFace.entries.forEach { deleteReference(medicineId, it) }
        references.listFiles()
            ?.filter { it.name.startsWith("medicine-$medicineId-") }
            ?.forEach { it.delete() }
    }

    /** One shape of a medicine, both its faces: what removing a shape deletes. */
    fun deleteShape(medicineId: Long, shape: Int) {
        ReferenceFace.entries.forEach { deleteReference(medicineId, it, shape) }
    }

    private val overrides: File
        get() = File(context.filesDir, "overrides").apply { mkdirs() }

    /**
     * The one and only place a dose photo is written, and it is reachable only from the override.
     * A dose that passes writes nothing at all (SPEC.md section 4).
     */
    fun overrideFile(eventId: Long): File = File(overrides, "dose-$eventId.jpg")

    /**
     * The photo that goes with a help request, one per dose.
     *
     * It is not evidence and it is not kept: it goes in the cache beside the bottle-label
     * photographs rather than with the override photos. Per dose rather than one file reused,
     * because the outbox may still be retrying one request when the next is made, and the two
     * must not be the same bytes. If the system clears the cache before a retry goes out, the
     * message still goes as text: the words are the alert and the picture is the detail.
     */
    fun helpFile(eventId: Long): File =
        File(File(context.cacheDir, "shared").apply { mkdirs() }, "help-$eventId.jpg")

    /** Kept for a configurable retention, then deleted. The row keeps what the check said. */
    fun deleteOverridePhoto(eventId: Long) {
        overrideFile(eventId).delete()
    }
}

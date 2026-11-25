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

    fun referenceFile(medicineId: Long, face: ReferenceFace): File =
        File(references, "medicine-$medicineId-${face.name.lowercase()}.jpg")

    /** Where the system camera writes, which is straight into its final place. */
    fun referenceUri(medicineId: Long, face: ReferenceFace): Uri {
        val file = referenceFile(medicineId, face)
        file.parentFile?.mkdirs()
        return FileProvider.getUriForFile(context, "${context.packageName}.files", file)
    }

    /** Retaking replaces, so an old photo is gone rather than kept alongside the new one. */
    fun deleteReference(medicineId: Long, face: ReferenceFace) {
        referenceFile(medicineId, face).delete()
    }

    fun deleteReferences(medicineId: Long) {
        ReferenceFace.entries.forEach { deleteReference(medicineId, it) }
    }

    private val overrides: File
        get() = File(context.filesDir, "overrides").apply { mkdirs() }

    /**
     * The one and only place a dose photo is written, and it is reachable only from the override.
     * A dose that passes writes nothing at all (SPEC.md section 4).
     */
    fun overrideFile(eventId: Long): File = File(overrides, "dose-$eventId.jpg")

    /** Kept for a configurable retention, then deleted. The row keeps what the check said. */
    fun deleteOverridePhoto(eventId: Long) {
        overrideFile(eventId).delete()
    }
}

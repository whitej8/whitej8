package com.pillcheck.data.repo

import com.pillcheck.data.local.DoseSignatureDao
import com.pillcheck.vision.DoseSignature

/** The learned whole-dose signature per dose time. Features only, never images. */
class SignatureRepository(private val dao: DoseSignatureDao) {

    suspend fun forSlot(slotId: String): DoseSignature? = dao.bySlot(slotId)?.toDomain()

    /** Called on every matching photo, which is how the signature becomes usable at ten. */
    suspend fun fold(slotId: String, descriptor: FloatArray): DoseSignature {
        val existing = dao.bySlot(slotId)?.toDomain()
        val updated = if (existing == null || existing.sampleCount == 0) {
            DoseSignature.seed(slotId, descriptor)
        } else {
            existing.updated(descriptor)
        }
        dao.upsert(updated.toEntity())
        return updated
    }

    /** A prescription change makes the old signature describe a dose that no longer exists. */
    suspend fun reset(slotId: String) = dao.delete(slotId)
}

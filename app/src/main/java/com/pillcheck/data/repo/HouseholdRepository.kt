package com.pillcheck.data.repo

import com.pillcheck.data.local.HouseholdDao
import com.pillcheck.data.local.HouseholdEntity
import com.pillcheck.data.prefs.SettingsStore
import com.pillcheck.data.remote.Relay
import com.pillcheck.domain.Household
import com.pillcheck.domain.Role
import com.pillcheck.pairing.PairingCodec
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/**
 * Pairing: the patient phone shows a QR, the watcher scans it. That creates the household in
 * Firestore under anonymous auth, and the security rules then allow only those two uids.
 *
 * Unpairing is hers alone, and the watcher phone is told, so silence is never mistaken for
 * missed doses.
 */
class HouseholdRepository(
    private val dao: HouseholdDao,
    private val relay: Relay,
    private val settings: SettingsStore,
) {

    sealed interface PairingState {
        data object RelayUnavailable : PairingState
        data class ShowingCode(val qrPayload: String, val householdId: String) : PairingState
        data class Failed(val message: String) : PairingState
    }

    fun observe(): Flow<Household?> = dao.observe().map { it?.toDomain() }

    suspend fun current(): Household? = dao.current()?.toDomain()

    /** Patient side. Creates the household and returns the payload to put in the QR. */
    suspend fun startPairing(): PairingState {
        if (!relay.isConfigured) return PairingState.RelayUnavailable
        val uid = relay.signIn() ?: return PairingState.Failed("Could not reach the relay.")
        val code = PairingCodec.newCode()
        return runCatching {
            val householdId = relay.createHousehold(uid, code)
            dao.upsert(
                HouseholdEntity(
                    id = householdId,
                    patientUid = uid,
                    watcherUid = null,
                    pairedAt = System.currentTimeMillis(),
                    unpairedAt = null,
                ),
            )
            settings.setHouseholdId(householdId)
            settings.setRole(Role.PATIENT)
            PairingState.ShowingCode(
                qrPayload = PairingCodec.encode(PairingCodec.Payload(householdId, code)),
                householdId = householdId,
            )
        }.getOrElse { PairingState.Failed(it.message ?: "Pairing failed.") }
    }

    /** Watcher side. Returns true once the household accepted this phone. */
    suspend fun completePairing(scanned: String): Boolean {
        if (!relay.isConfigured) return false
        val payload = PairingCodec.decode(scanned) ?: return false
        val uid = relay.signIn() ?: return false
        if (!relay.joinHousehold(payload.householdId, payload.code, uid)) return false
        dao.upsert(
            HouseholdEntity(
                id = payload.householdId,
                patientUid = "",
                watcherUid = uid,
                pairedAt = System.currentTimeMillis(),
                unpairedAt = null,
            ),
        )
        settings.setHouseholdId(payload.householdId)
        settings.setRole(Role.WATCHER)
        return true
    }

    /** Patient side only. */
    suspend fun unpair() {
        val householdId = settings.currentHouseholdId() ?: return
        runCatching { relay.unpair(householdId) }
        dao.clear()
        settings.clearPairing()
    }

    /** Watcher side, driven by the household listener. */
    suspend fun applyMirroredHousehold(
        patientUid: String?,
        watcherUid: String?,
        pairedAt: Long?,
        unpairedAt: Long?,
    ) {
        val existing = dao.current() ?: return
        dao.upsert(
            existing.copy(
                patientUid = patientUid ?: existing.patientUid,
                watcherUid = watcherUid,
                pairedAt = pairedAt ?: existing.pairedAt,
                unpairedAt = unpairedAt,
            ),
        )
    }

    suspend fun registerToken(token: String) {
        val householdId = settings.currentHouseholdId() ?: return
        val uid = relay.signIn() ?: return
        runCatching { relay.registerDeviceToken(householdId, uid, token) }
    }
}

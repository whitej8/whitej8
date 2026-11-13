package com.pillcheck.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pillcheck.domain.HeldDosePolicy
import com.pillcheck.domain.HouseholdSettings
import com.pillcheck.domain.Role
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore("pillcheck_settings")

/**
 * Device-local settings plus a mirror of the household settings she owns.
 *
 * The alert delay is hers to set. It is mirrored here on the watcher phone (written by the
 * relay) so that phone can run its own T+delay timer without asking anyone at alarm time.
 */
class SettingsStore(private val context: Context) {

    private object Keys {
        val ROLE = stringPreferencesKey("role")
        val DEVICE_UID = stringPreferencesKey("device_uid")
        val HOUSEHOLD_ID = stringPreferencesKey("household_id")
        val ONBOARDED = booleanPreferencesKey("onboarded")

        val ALERT_DELAY = intPreferencesKey("alert_delay_minutes")
        val SHARE_MED_NAMES = booleanPreferencesKey("share_med_names")
        val SHARE_PHOTOS = booleanPreferencesKey("share_photos")
        val PHOTO_RETENTION = intPreferencesKey("photo_retention_days")
        val APP_LOCK = booleanPreferencesKey("app_lock")
        val FULL_SCREEN_ALARM = booleanPreferencesKey("full_screen_alarm")
        val HELD_POLICY = stringPreferencesKey("held_dose_policy")
        val SECOND_OPINION = booleanPreferencesKey("second_opinion")
        val ESCALATE = booleanPreferencesKey("escalate_second_alert")

        val ALERT_SOUND = booleanPreferencesKey("alert_sound")
        val HOME_SET = booleanPreferencesKey("home_set")
        val CALENDAR_TRIP_HOMES = booleanPreferencesKey("calendar_trip_homes")
    }

    val role: Flow<Role> = context.dataStore.data.map { prefs ->
        prefs[Keys.ROLE]?.let { runCatching { Role.valueOf(it) }.getOrNull() } ?: Role.UNSET
    }

    val householdId: Flow<String?> = context.dataStore.data.map { it[Keys.HOUSEHOLD_ID] }

    val onboarded: Flow<Boolean> = context.dataStore.data.map { it[Keys.ONBOARDED] ?: false }

    val settings: Flow<HouseholdSettings> = context.dataStore.data.map { prefs ->
        HouseholdSettings(
            alertDelayMinutes = prefs[Keys.ALERT_DELAY]
                ?: HouseholdSettings.DEFAULT_ALERT_DELAY_MINUTES,
            shareMedNames = prefs[Keys.SHARE_MED_NAMES] ?: false,
            sharePhotos = prefs[Keys.SHARE_PHOTOS] ?: false,
            photoRetentionDays = prefs[Keys.PHOTO_RETENTION] ?: 30,
            appLockEnabled = prefs[Keys.APP_LOCK] ?: false,
            fullScreenAlarm = prefs[Keys.FULL_SCREEN_ALARM] ?: false,
            heldDosePolicy = prefs[Keys.HELD_POLICY]
                ?.let { runCatching { HeldDosePolicy.valueOf(it) }.getOrNull() }
                ?: HeldDosePolicy.EMPTY_PALM_PHOTO,
            secondOpinionEnabled = prefs[Keys.SECOND_OPINION] ?: true,
            escalateSecondAlert = prefs[Keys.ESCALATE] ?: true,
        )
    }

    val alertSoundEnabled: Flow<Boolean> =
        context.dataStore.data.map { it[Keys.ALERT_SOUND] ?: true }

    val homeConfigured: Flow<Boolean> = context.dataStore.data.map { it[Keys.HOME_SET] ?: false }

    val calendarTripHomes: Flow<Boolean> =
        context.dataStore.data.map { it[Keys.CALENDAR_TRIP_HOMES] ?: false }

    suspend fun currentSettings(): HouseholdSettings = settings.first()

    suspend fun currentRole(): Role = role.first()

    suspend fun currentHouseholdId(): String? = householdId.first()

    /** Stable per-install id, used as the device id the Firestore rules check. */
    suspend fun deviceUid(): String {
        context.dataStore.data.first()[Keys.DEVICE_UID]?.let { return it }
        val generated = java.util.UUID.randomUUID().toString()
        context.dataStore.edit { it[Keys.DEVICE_UID] = generated }
        return generated
    }

    suspend fun setRole(role: Role) = edit { it[Keys.ROLE] = role.name }

    suspend fun setHouseholdId(id: String?) = edit { prefs ->
        if (id == null) prefs.remove(Keys.HOUSEHOLD_ID) else prefs[Keys.HOUSEHOLD_ID] = id
    }

    suspend fun setOnboarded(value: Boolean) = edit { it[Keys.ONBOARDED] = value }

    suspend fun setAlertDelayMinutes(minutes: Int) = edit {
        it[Keys.ALERT_DELAY] = HouseholdSettings.clampAlertDelay(minutes)
    }

    suspend fun setShareMedNames(value: Boolean) = edit { it[Keys.SHARE_MED_NAMES] = value }

    suspend fun setSharePhotos(value: Boolean) = edit { it[Keys.SHARE_PHOTOS] = value }

    suspend fun setPhotoRetentionDays(days: Int) = edit {
        it[Keys.PHOTO_RETENTION] = days.coerceIn(1, 365)
    }

    suspend fun setAppLock(value: Boolean) = edit { it[Keys.APP_LOCK] = value }

    suspend fun setFullScreenAlarm(value: Boolean) = edit { it[Keys.FULL_SCREEN_ALARM] = value }

    suspend fun setHeldDosePolicy(policy: HeldDosePolicy) = edit {
        it[Keys.HELD_POLICY] = policy.name
    }

    suspend fun setSecondOpinion(value: Boolean) = edit { it[Keys.SECOND_OPINION] = value }

    suspend fun setEscalateSecondAlert(value: Boolean) = edit { it[Keys.ESCALATE] = value }

    suspend fun setAlertSound(value: Boolean) = edit { it[Keys.ALERT_SOUND] = value }

    suspend fun setHomeConfigured(value: Boolean) = edit { it[Keys.HOME_SET] = value }

    suspend fun setCalendarTripHomes(value: Boolean) = edit {
        it[Keys.CALENDAR_TRIP_HOMES] = value
    }

    /** Applied on the watcher phone from a relayed settings document. */
    suspend fun applyMirroredSettings(
        alertDelayMinutes: Int?,
        shareMedNames: Boolean?,
        escalate: Boolean?,
    ) = edit { prefs ->
        alertDelayMinutes?.let { prefs[Keys.ALERT_DELAY] = HouseholdSettings.clampAlertDelay(it) }
        shareMedNames?.let { prefs[Keys.SHARE_MED_NAMES] = it }
        escalate?.let { prefs[Keys.ESCALATE] = it }
    }

    suspend fun clearPairing() = edit { prefs ->
        prefs.remove(Keys.HOUSEHOLD_ID)
    }

    private suspend fun edit(block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit) {
        context.dataStore.edit(block)
    }
}

package com.pillcheck.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.pillcheck.domain.AppSettings
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore("pillcheck_settings")

/** Everything they can change that is not a medicine, a dose time or the organizer layout. */
class SettingsStore(private val context: Context) {

    private object Keys {
        val ALERT_DELAY = intPreferencesKey("alert_delay_minutes")
        val CUTOFF_FRACTION = floatPreferencesKey("missed_cutoff_fraction")
        val EARLY_WINDOW_CAP = intPreferencesKey("early_window_cap_minutes")
        val REFILL_LEAD = intPreferencesKey("refill_reminder_lead_minutes")
        val FIRST_DOSE = intPreferencesKey("first_dose_minute_of_day")
        val TRAVEL_DISTANCE = intPreferencesKey("travel_distance_miles")
        val APP_LOCK = booleanPreferencesKey("app_lock")
        val FULL_SCREEN_ALARM = booleanPreferencesKey("full_screen_alarm")
        val UPDATE_URL = stringPreferencesKey("update_manifest_url")
        val ALARM_SOUND = stringPreferencesKey("alarm_sound_uri")
        val ALARM_CHANNEL_SERIAL = intPreferencesKey("alarm_channel_serial")

        val ONBOARDED = booleanPreferencesKey("onboarded")
        val TRAVEL_MODE = booleanPreferencesKey("travel_mode")
        val LAST_UPDATE_CHECK = longPreferencesKey("last_update_check")
        val RESET_TEXT_SENT = booleanPreferencesKey("reset_text_sent")
    }

    val settings: Flow<AppSettings> = context.dataStore.data.map { prefs ->
        AppSettings(
            alertDelayMinutes = prefs[Keys.ALERT_DELAY] ?: AppSettings.DEFAULT_ALERT_DELAY_MINUTES,
            missedCutoffFraction = prefs[Keys.CUTOFF_FRACTION]
                ?: AppSettings.DEFAULT_CUTOFF_FRACTION,
            earlyWindowCapMinutes = prefs[Keys.EARLY_WINDOW_CAP]
                ?: AppSettings.DEFAULT_EARLY_WINDOW_CAP_MINUTES,
            refillReminderLeadMinutes = prefs[Keys.REFILL_LEAD] ?: 60,
            firstDoseMinuteOfDay = prefs[Keys.FIRST_DOSE]
                ?: AppSettings.DEFAULT_FIRST_DOSE_MINUTE,
            travelDistanceMiles = prefs[Keys.TRAVEL_DISTANCE]
                ?: AppSettings.DEFAULT_TRAVEL_DISTANCE_MILES,
            appLockEnabled = prefs[Keys.APP_LOCK] ?: false,
            fullScreenAlarm = prefs[Keys.FULL_SCREEN_ALARM] ?: false,
            updateManifestUrl = prefs[Keys.UPDATE_URL].orEmpty(),
            alarmSoundUri = prefs[Keys.ALARM_SOUND].orEmpty(),
            alarmChannelSerial = prefs[Keys.ALARM_CHANNEL_SERIAL] ?: 0,
        )
    }

    val onboarded: Flow<Boolean> = context.dataStore.data.map { it[Keys.ONBOARDED] ?: false }

    val travelMode: Flow<Boolean> = context.dataStore.data.map { it[Keys.TRAVEL_MODE] ?: false }

    suspend fun current(): AppSettings = settings.first()

    suspend fun isOnboarded(): Boolean = onboarded.first()

    suspend fun isTravelMode(): Boolean = travelMode.first()

    /** Minutes past midnight, clamped to a real time of day. */
    suspend fun setFirstDoseMinuteOfDay(minuteOfDay: Int) = edit {
        it[Keys.FIRST_DOSE] = minuteOfDay.coerceIn(0, 23 * 60 + 59)
    }

    suspend fun setAlertDelayMinutes(minutes: Int) = edit {
        it[Keys.ALERT_DELAY] = AppSettings.clampAlertDelay(minutes)
    }

    suspend fun setMissedCutoffFraction(fraction: Float) = edit {
        it[Keys.CUTOFF_FRACTION] = fraction.coerceIn(0.1f, 0.5f)
    }

    suspend fun setEarlyWindowCapMinutes(minutes: Int) = edit {
        it[Keys.EARLY_WINDOW_CAP] = minutes.coerceIn(5, 240)
    }

    suspend fun setRefillReminderLeadMinutes(minutes: Int) = edit {
        it[Keys.REFILL_LEAD] = minutes.coerceIn(0, 12 * 60)
    }

    suspend fun setTravelDistanceMiles(miles: Int) = edit {
        it[Keys.TRAVEL_DISTANCE] = miles.coerceIn(25, 3_000)
    }

    suspend fun setAppLock(enabled: Boolean) = edit { it[Keys.APP_LOCK] = enabled }

    suspend fun setFullScreenAlarm(enabled: Boolean) = edit {
        it[Keys.FULL_SCREEN_ALARM] = enabled
    }

    suspend fun setUpdateManifestUrl(url: String) = edit { it[Keys.UPDATE_URL] = url.trim() }

    /**
     * Pick the alarm sound, and move the channel on so the phone actually plays it.
     *
     * The serial only ever goes up: a channel id that came back round to one Android has
     * already seen would be answered with that channel's remembered sound.
     */
    suspend fun setAlarmSound(uri: String) {
        val current = context.dataStore.data.first()
        if (current[Keys.ALARM_SOUND].orEmpty() == uri.trim()) return
        val serial = (current[Keys.ALARM_CHANNEL_SERIAL] ?: 0) + 1
        edit {
            it[Keys.ALARM_SOUND] = uri.trim()
            it[Keys.ALARM_CHANNEL_SERIAL] = serial
        }
    }

    suspend fun setOnboarded(value: Boolean) = edit { it[Keys.ONBOARDED] = value }

    suspend fun setTravelMode(value: Boolean) = edit { it[Keys.TRAVEL_MODE] = value }

    suspend fun lastUpdateCheck(): Long = context.dataStore.data.first()[Keys.LAST_UPDATE_CHECK] ?: 0L

    suspend fun setLastUpdateCheck(at: Long) = edit { it[Keys.LAST_UPDATE_CHECK] = at }

    /** True the first time this install reaches a finished setup, so the reset text goes once. */
    suspend fun markResetTextSent(): Boolean {
        val already = context.dataStore.data.first()[Keys.RESET_TEXT_SENT] ?: false
        if (already) return false
        edit { it[Keys.RESET_TEXT_SENT] = true }
        return true
    }

    private suspend fun edit(
        block: (androidx.datastore.preferences.core.MutablePreferences) -> Unit,
    ) {
        context.dataStore.edit(block)
    }
}

package com.dosed.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.dosed.domain.DoseWindows
import com.dosed.ui.theme.DEFAULT_TEXT_SP
import com.dosed.ui.theme.TEXT_SIZE_RANGE
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.preferences: DataStore<Preferences> by preferencesDataStore(name = "dosed")

/**
 * Every number in the app, with its default and its range.
 *
 * They live in one place and out of the daily path, so the no-choices principle holds where it
 * matters. The defaults are chosen so that the app is correct without anyone opening the settings
 * screen (SPEC.md section 13).
 *
 * Two things deliberately are not here. The match, plausible-match and lookalike thresholds stay
 * constants in pure Kotlin: a slider that quietly loosens the check is a way to break it with no
 * symptom. And the medicines are rows in Room, not preferences.
 */
data class Settings(
    /** How long before the alarm sounds again. Ten is a hard floor: Doze throttles exact alarms. */
    val alertDelayMinutes: Int = 10,
    /**
     * How long either side of a dose time it can be taken, in hours. One number for every dose,
     * which is a thing a person can hold in their head (SPEC.md section 3).
     */
    val doseWindowHours: Int = 4,
    /** After rejoining the home network. */
    val homeOffsetMinutes: Int = 5,
    /** How often a dose held for home sounds again while still away. */
    val heldRealarmHours: Int = 4,
    /** How long a held dose goes untaken before the caregiver is told. */
    val awayAlertHours: Int = 8,
    /** How often the Wi-Fi network is read while a dose waits for home. */
    val homeCheckMinutes: Int = 15,
    /** How long the pills must be steady before the camera fires, in tenths of a second. */
    /** Not a wait: the local verdict shows at once and this bounds how long an answer may arrive. */
    val secondOpinionTimeoutSeconds: Int = 30,
    val secondOpinionOn: Boolean = true,
    /** The same failure this many times and the screen offers a manual clear and the call button. */
    val repeatedFailureThreshold: Int = 3,
    /** Bottle stock, not total. Overridable per medicine, because pack sizes differ. */
    val reorderAtUnits: Int = 20,
    val photoRetentionDays: Int = 30,
    val fullScreenAlarm: Boolean = true,
    /**
     * Two doses, twelve hours apart, with the times not set by hand.
     *
     * It is stored rather than worked out from the schedule, because a switch that reads itself
     * back off the thing it just changed cannot be switched off. When the schedule contradicts
     * it, the schedule wins and this is turned off: an import that found three dose times has
     * found three dose times (SPEC.md section 8).
     */
    val autoSplitDay: Boolean = true,
    /**
     * Whether setup has been through once.
     *
     * It decides where the app opens, because a first launch that lands on an empty Today
     * leaves somebody looking at a screen with nothing on it and no way of knowing that a
     * wizard exists at all (SPEC.md section 14). Set when the wizard is finished or left,
     * never by the app deciding on its own that enough has been entered.
     */
    val setupSeen: Boolean = false,
    /**
     * Which step of setup it had got to, by name. Empty means the beginning.
     *
     * The step used to live only in saved instance state, which survives a rotation and nothing
     * else: a new build over the top kept every medicine and every dose time and still reopened
     * setup at the permissions screen, so the way back to where they were was tapping forward
     * through screens they had already filled in (user, 2026-12-07). Stored by name rather than
     * by number, so a step inserted or moved cannot send somebody to the wrong screen; a name
     * that no longer exists falls back to the beginning. Cleared when setup is finished.
     */
    val setupStep: String = "",
    /**
     * How big the text that carries information is, in sp. Zero means never set.
     *
     * Not a scale factor and not a preference tucked away in Settings: it is asked for on the
     * intro screen, under the paragraph it resizes, because every screen after it is unreadable
     * if this is wrong (user, 2026-12-07).
     */
    val baseTextSp: Int = 0,
    /** Null is the device's own alarm sound. Silent is not offered. */
    val alarmSoundUri: String? = null,
    val organizerRows: Int = 7,
    val organizerColumns: Int = 1,
    /**
     * The person's own name, which leads every caregiver message and is the MMS subject, because
     * a caregiver may be looking after more than one person (SPEC.md section 6).
     */
    val nameOnMessages: String = "",
) {
    val windows: DoseWindows.Settings
        get() = DoseWindows.Settings(windowMinutes = doseWindowHours * 60)

}

/** The size of the text that carries information, as the app should use it. */
val Settings.textSp: Int get() = if (baseTextSp in TEXT_SIZE_RANGE) baseTextSp else DEFAULT_TEXT_SP

class SettingsStore(context: Context) {

    private val store = context.applicationContext.preferences

    val settings: Flow<Settings> = store.data.map { it.toSettings() }

    suspend fun current(): Settings = settings.first()

    suspend fun setInt(setting: IntSetting, value: Int) {
        store.edit { it[setting.key] = value.coerceIn(setting.range) }
    }

    suspend fun setBoolean(setting: BooleanSetting, value: Boolean) {
        store.edit { it[setting.key] = value }
    }

    suspend fun setText(setting: TextSetting, value: String) {
        store.edit { it[setting.key] = value }
    }

    /** Every number, with the range it is held to. The screen reads these rather than repeating them. */
    enum class IntSetting(
        val label: String,
        val key: Preferences.Key<Int>,
        val range: IntRange,
        val step: Int,
        val unit: String,
        val note: String = "",
    ) {
        TEXT_SIZE(
            "Text size", intPreferencesKey("baseTextSp"),
            TEXT_SIZE_RANGE, 1, "pt",
            "The size of anything that matters. Headings stay bigger and notes stay smaller, in proportion",
        ),
        ALERT_DELAY(
            "Sounds again every", intPreferencesKey("alertDelayMinutes"), 10..60, 5, "min",
            "Ten is a floor: Android throttles exact alarms in Doze to about one every nine minutes",
        ),
        DOSE_WINDOW(
            "Dose window", intPreferencesKey("doseWindowHours"), 1..12, 1, "h either side",
            "How long either side of a dose time it can be taken. Outside it, Today counts down to the next one",
        ),
        HOME_OFFSET(
            "Sounds again after getting home", intPreferencesKey("homeOffsetMinutes"), 0..60, 5, "min",
        ),
        HELD_REALARM(
            "A held dose sounds again every", intPreferencesKey("heldRealarmHours"), 1..12, 1, "h",
        ),
        AWAY_ALERT(
            "Tell the caregiver after", intPreferencesKey("awayAlertHours"), 1..24, 1, "h",
        ),
        HOME_CHECK(
            "Check the network every", intPreferencesKey("homeCheckMinutes"), 5..60, 5, "min",
        ),
        SECOND_OPINION_TIMEOUT(
            "Second opinion may arrive within", intPreferencesKey("secondOpinionTimeoutSeconds"), 5..120, 5, "s",
            "Not a wait: the verdict shows at once",
        ),
        REPEATED_FAILURE(
            "Offer a manual clear after", intPreferencesKey("repeatedFailureThreshold"), 2..10, 1, "failures",
        ),
        REORDER_AT(
            "Reorder at", intPreferencesKey("reorderAtUnits"), 0..500, 5, "in the bottle",
        ),
        PHOTO_RETENTION(
            "Keep override photos for", intPreferencesKey("photoRetentionDays"), 1..365, 1, "days",
        ),
        ORGANIZER_ROWS("Pill box rows", intPreferencesKey("organizerRows"), 1..31, 1, ""),
        ORGANIZER_COLUMNS("Pill box columns", intPreferencesKey("organizerColumns"), 1..8, 1, ""),
    }

    enum class BooleanSetting(val label: String, val key: Preferences.Key<Boolean>, val note: String = "") {
        SECOND_OPINION(
            "Second opinion", booleanPreferencesKey("secondOpinionOn"),
            "Off means no photo ever leaves the phone",
        ),
        FULL_SCREEN_ALARM(
            "Alarm on the lock screen", booleanPreferencesKey("fullScreenAlarm"),
        ),
        AUTO_SPLIT(
            "Split the day automatically", booleanPreferencesKey("autoSplitDay"),
            "Two doses, twelve hours apart. Off means you set each time",
        ),

        /** Not shown on the settings screen: it is state, not a choice to make there. */
        SETUP_SEEN("Setup has been through once", booleanPreferencesKey("setupSeen")),
    }

    enum class TextSetting(val label: String, val key: Preferences.Key<String>, val note: String = "") {
        NAME_ON_MESSAGES(
            "Name on messages", stringPreferencesKey("nameOnMessages"),
            "Leads every message to your caregiver, who may be looking after more than one person",
        ),
        ALARM_SOUND("Alarm sound", stringPreferencesKey("alarmSoundUri")),

        /** Not shown on the settings screen: it is state, not a choice to make there. */
        SETUP_STEP("Where setup had got to", stringPreferencesKey("setupStep")),
    }

    fun valueOf(settings: Settings, setting: IntSetting): Int = when (setting) {
        IntSetting.TEXT_SIZE -> settings.textSp
        IntSetting.ALERT_DELAY -> settings.alertDelayMinutes
        IntSetting.DOSE_WINDOW -> settings.doseWindowHours
        IntSetting.HOME_OFFSET -> settings.homeOffsetMinutes
        IntSetting.HELD_REALARM -> settings.heldRealarmHours
        IntSetting.AWAY_ALERT -> settings.awayAlertHours
        IntSetting.HOME_CHECK -> settings.homeCheckMinutes
        IntSetting.SECOND_OPINION_TIMEOUT -> settings.secondOpinionTimeoutSeconds
        IntSetting.REPEATED_FAILURE -> settings.repeatedFailureThreshold
        IntSetting.REORDER_AT -> settings.reorderAtUnits
        IntSetting.PHOTO_RETENTION -> settings.photoRetentionDays
        IntSetting.ORGANIZER_ROWS -> settings.organizerRows
        IntSetting.ORGANIZER_COLUMNS -> settings.organizerColumns
    }

    fun valueOf(settings: Settings, setting: BooleanSetting): Boolean = when (setting) {
        BooleanSetting.SECOND_OPINION -> settings.secondOpinionOn
        BooleanSetting.FULL_SCREEN_ALARM -> settings.fullScreenAlarm
        BooleanSetting.AUTO_SPLIT -> settings.autoSplitDay
        BooleanSetting.SETUP_SEEN -> settings.setupSeen
    }

    private fun Preferences.toSettings(): Settings {
        val defaults = Settings()
        fun int(setting: IntSetting, fallback: Int) = this[setting.key] ?: fallback
        return Settings(
            baseTextSp = int(IntSetting.TEXT_SIZE, defaults.baseTextSp),
            alertDelayMinutes = int(IntSetting.ALERT_DELAY, defaults.alertDelayMinutes),
            doseWindowHours = int(IntSetting.DOSE_WINDOW, defaults.doseWindowHours),
            homeOffsetMinutes = int(IntSetting.HOME_OFFSET, defaults.homeOffsetMinutes),
            heldRealarmHours = int(IntSetting.HELD_REALARM, defaults.heldRealarmHours),
            awayAlertHours = int(IntSetting.AWAY_ALERT, defaults.awayAlertHours),
            homeCheckMinutes = int(IntSetting.HOME_CHECK, defaults.homeCheckMinutes),
            secondOpinionTimeoutSeconds = int(
                IntSetting.SECOND_OPINION_TIMEOUT,
                defaults.secondOpinionTimeoutSeconds,
            ),
            secondOpinionOn = this[BooleanSetting.SECOND_OPINION.key] ?: defaults.secondOpinionOn,
            repeatedFailureThreshold = int(IntSetting.REPEATED_FAILURE, defaults.repeatedFailureThreshold),
            reorderAtUnits = int(IntSetting.REORDER_AT, defaults.reorderAtUnits),
            photoRetentionDays = int(IntSetting.PHOTO_RETENTION, defaults.photoRetentionDays),
            fullScreenAlarm = this[BooleanSetting.FULL_SCREEN_ALARM.key] ?: defaults.fullScreenAlarm,
            autoSplitDay = this[BooleanSetting.AUTO_SPLIT.key] ?: defaults.autoSplitDay,
            setupSeen = this[BooleanSetting.SETUP_SEEN.key] ?: defaults.setupSeen,
            setupStep = this[TextSetting.SETUP_STEP.key] ?: defaults.setupStep,
            alarmSoundUri = this[TextSetting.ALARM_SOUND.key],
            organizerRows = int(IntSetting.ORGANIZER_ROWS, defaults.organizerRows),
            organizerColumns = int(IntSetting.ORGANIZER_COLUMNS, defaults.organizerColumns),
            nameOnMessages = this[TextSetting.NAME_ON_MESSAGES.key] ?: defaults.nameOnMessages,
        )
    }
}

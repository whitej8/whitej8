package com.dosed.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore

private val Context.preferences: DataStore<Preferences> by preferencesDataStore(name = "dosed")

/**
 * Every number in the app is configurable, and they all live here (SPEC.md section 13).
 *
 * Nothing is read or written yet: a typed value arrives with the work that needs it, together
 * with its default and its range, so there is never a preference key nothing reads.
 *
 * Two things never come here. The match, plausible-match and lookalike thresholds stay constants
 * in pure Kotlin, tuned against the photo corpus and covered by tests: a slider that quietly
 * loosens the check is a way to break it with no symptom. And the medicines themselves are rows
 * in Room, not preferences.
 */
class SettingsStore(context: Context) {

    val dataStore: DataStore<Preferences> = context.applicationContext.preferences
}

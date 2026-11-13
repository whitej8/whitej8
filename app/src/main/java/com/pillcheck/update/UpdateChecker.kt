package com.pillcheck.update

import android.content.Context
import android.util.Log
import com.pillcheck.BuildConfig
import com.pillcheck.data.prefs.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/**
 * No Play Store listing means no update channel, so the app checks one itself: a small JSON
 * manifest on a static host (a GitHub Release works), read on launch and weekly.
 *
 * ```json
 * {
 *   "versionCode": 2,
 *   "versionName": "0.2.0",
 *   "apkUrl": "https://example.com/pillcheck/pill-check-0.2.0.apk",
 *   "notes": "Organizer fill check"
 * }
 * ```
 */
class UpdateChecker(
    private val context: Context,
    private val settings: SettingsStore,
) {

    data class Release(
        val versionCode: Int,
        val versionName: String,
        val apkUrl: String,
        val notes: String?,
    )

    sealed interface Outcome {
        data object UpToDate : Outcome
        data object NotConfigured : Outcome
        data class Available(val release: Release) : Outcome
        data class Failed(val reason: String) : Outcome
    }

    val currentVersionCode: Int get() = BuildConfig.VERSION_CODE
    val currentVersionName: String get() = BuildConfig.VERSION_NAME

    suspend fun check(force: Boolean = false): Outcome = withContext(Dispatchers.IO) {
        val url = manifestUrl()
        if (url.isBlank() || url.contains("example.invalid")) return@withContext Outcome.NotConfigured

        val now = System.currentTimeMillis()
        if (!force && now - settings.lastUpdateCheck() < CHECK_INTERVAL_MS) {
            return@withContext Outcome.UpToDate
        }

        val body = runCatching { fetch(url) }
            .onFailure { Log.w(TAG, "update check failed", it) }
            .getOrElse { return@withContext Outcome.Failed(it.message ?: "Could not reach the host") }

        settings.setLastUpdateCheck(now)

        val release = runCatching {
            val json = JSONObject(body)
            Release(
                versionCode = json.getInt("versionCode"),
                versionName = json.optString("versionName", "?"),
                apkUrl = json.getString("apkUrl"),
                notes = json.optString("notes").takeIf { it.isNotBlank() },
            )
        }.getOrElse { return@withContext Outcome.Failed("Release manifest was not readable") }

        // Only plain HTTPS: an APK fetched over http could be swapped in transit.
        if (!release.apkUrl.startsWith("https://")) {
            return@withContext Outcome.Failed("Release APK must be served over HTTPS")
        }
        if (release.versionCode <= currentVersionCode) return@withContext Outcome.UpToDate
        Outcome.Available(release)
    }

    private suspend fun manifestUrl(): String =
        settings.current().updateManifestUrl.ifBlank { BuildConfig.DEFAULT_UPDATE_MANIFEST_URL }

    private fun fetch(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        return try {
            connection.connectTimeout = TIMEOUT_MS
            connection.readTimeout = TIMEOUT_MS
            connection.requestMethod = "GET"
            // A generic client name: the update host has no business learning whose phone this is.
            connection.setRequestProperty("User-Agent", "PillCheck/${currentVersionName}")
            if (connection.responseCode !in 200..299) {
                error("Release manifest returned ${connection.responseCode}")
            }
            connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private companion object {
        const val TAG = "UpdateChecker"
        const val TIMEOUT_MS = 15_000
        const val CHECK_INTERVAL_MS = 7L * 24 * 60 * 60 * 1000
    }
}

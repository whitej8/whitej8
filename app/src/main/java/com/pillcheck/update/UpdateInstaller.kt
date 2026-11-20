package com.pillcheck.update

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.util.Log
import com.pillcheck.MainActivity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Downloads the release APK and hands it to [PackageInstaller]; they confirm the install.
 *
 * Every release is signed with the same key, so Android refuses an APK signed with a different
 * one. That is the only thing standing between a release host and their phone, which is why the
 * manifest and the APK are both required to be HTTPS.
 */
class UpdateInstaller(private val context: Context) {

    sealed interface Outcome {
        data object Started : Outcome
        data class Failed(val reason: String) : Outcome
    }

    suspend fun download(release: UpdateChecker.Release): File? = withContext(Dispatchers.IO) {
        val dir = File(context.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val file = File(dir, "pill-check-${release.versionCode}.apk")
        runCatching {
            val connection = URL(release.apkUrl).openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = TIMEOUT_MS
                connection.readTimeout = TIMEOUT_MS
                if (connection.responseCode !in 200..299) {
                    error("APK download returned ${connection.responseCode}")
                }
                connection.inputStream.use { input ->
                    file.outputStream().use(input::copyTo)
                }
            } finally {
                connection.disconnect()
            }
            file
        }.onFailure {
            Log.w(TAG, "download failed", it)
            file.delete()
        }.getOrNull()
    }

    suspend fun install(apk: File): Outcome = withContext(Dispatchers.IO) {
        if (!apk.exists() || apk.length() == 0L) return@withContext Outcome.Failed("APK is missing")
        runCatching {
            val installer = context.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL,
            )
            val sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                session.openWrite("pill-check", 0, apk.length()).use { output ->
                    apk.inputStream().use { it.copyTo(output) }
                    session.fsync(output)
                }
                session.commit(statusIntent(sessionId).intentSender)
            }
            Outcome.Started as Outcome
        }.getOrElse { error ->
            Log.w(TAG, "install failed", error)
            Outcome.Failed(error.message ?: "Install could not be started")
        }
    }

    private fun statusIntent(sessionId: Int): PendingIntent = PendingIntent.getActivity(
        context,
        sessionId,
        Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
    )

    private companion object {
        const val TAG = "UpdateInstaller"
        const val TIMEOUT_MS = 30_000
    }
}

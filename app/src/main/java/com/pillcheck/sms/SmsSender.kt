package com.pillcheck.sms

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SmsManager
import android.util.Log
import androidx.core.content.ContextCompat

/**
 * Sends from their phone's own SIM. No server and no gateway, so the people on the list need
 * nothing installed and carrier rates follow their plan.
 */
class SmsSender(private val context: Context) {

    val hasPermission: Boolean
        get() = ContextCompat.checkSelfPermission(context, Manifest.permission.SEND_SMS) ==
            PackageManager.PERMISSION_GRANTED

    sealed interface Outcome {
        data object Sent : Outcome
        data class Failed(val reason: String, val retryable: Boolean) : Outcome
    }

    @SuppressLint("MissingPermission")
    fun send(number: String, body: String): Outcome {
        if (!hasPermission) {
            return Outcome.Failed("SMS permission not granted", retryable = true)
        }
        val manager = manager()
            ?: return Outcome.Failed("No SMS service on this phone", retryable = false)

        return runCatching {
            // A text with several medicine names can exceed one message, so it always goes out
            // as a multipart message rather than being silently truncated.
            val parts = manager.divideMessage(body)
            if (parts.size <= 1) {
                manager.sendTextMessage(number, null, body, null, null)
            } else {
                manager.sendMultipartTextMessage(number, null, parts, null, null)
            }
            Outcome.Sent as Outcome
        }.getOrElse { error ->
            Log.w(TAG, "send to $number failed", error)
            Outcome.Failed(error.message ?: error::class.java.simpleName, retryable = true)
        }
    }

    private fun manager(): SmsManager? = runCatching {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            context.getSystemService(SmsManager::class.java)
        } else {
            @Suppress("DEPRECATION")
            SmsManager.getDefault()
        }
    }.getOrNull()

    private companion object {
        const val TAG = "SmsSender"
    }
}

package com.pillcheck

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.lifecycleScope
import com.pillcheck.notify.Notifications
import com.pillcheck.ui.AppLockGate
import com.pillcheck.ui.PillCheckNavHost
import com.pillcheck.ui.theme.PillCheckTheme
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {

    /** Set when the alarm's "Take now" opened the app; consumed by the nav host. */
    private val captureRequest: MutableState<String?> = mutableStateOf(null)
    private val fillRequest: MutableState<Boolean> = mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = PillCheckApp.graph(this)
        readIntent(intent)

        setContent {
            PillCheckTheme {
                val onboarded by produceState(initialValue = true) {
                    graph.settings.onboarded.collect { value = it }
                }
                val lockEnabled by produceState(initialValue = false) {
                    graph.settings.settings.collect { value = it.appLockEnabled }
                }
                var unlocked by remember { mutableStateOf(false) }

                if (lockEnabled && !unlocked) {
                    AppLockGate(onUnlocked = { unlocked = true })
                } else {
                    PillCheckNavHost(
                        onboarded = onboarded,
                        initialCaptureEventId = captureRequest.value,
                        onCaptureHandled = { captureRequest.value = null },
                        openFill = fillRequest.value,
                        onFillHandled = { fillRequest.value = false },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        // The spec's GPS check: each time they open the app, see whether they are far from home.
        lifecycleScope.launch {
            runCatching { PillCheckApp.graph(this@MainActivity).coordinator.announceResetIfFresh() }
        }
    }

    private fun readIntent(intent: Intent?) {
        intent?.getStringExtra(EXTRA_CAPTURE_EVENT_ID)?.let { captureRequest.value = it }
        if (intent?.getBooleanExtra(EXTRA_OPEN_FILL, false) == true) fillRequest.value = true
    }

    companion object {
        const val EXTRA_CAPTURE_EVENT_ID = "captureEventId"
        const val EXTRA_OPEN_FILL = "openFill"

        fun captureIntent(context: Context, eventId: String): Intent =
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_CAPTURE_EVENT_ID, eventId)
            }

        fun capturePendingIntent(context: Context, eventId: String): PendingIntent =
            PendingIntent.getActivity(
                context,
                Notifications.notificationId("capture|$eventId"),
                captureIntent(context, eventId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

        fun fillIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_OPEN_FILL, true)
            }

        fun fillPendingIntent(context: Context): PendingIntent = PendingIntent.getActivity(
            context,
            Notifications.notificationId("fill"),
            fillIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}

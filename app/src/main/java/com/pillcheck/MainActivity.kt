package com.pillcheck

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
import com.pillcheck.domain.Role
import com.pillcheck.ui.AppLockGate
import com.pillcheck.ui.PillCheckNavHost
import com.pillcheck.ui.theme.PillCheckTheme

class MainActivity : FragmentActivity() {

    /** Set when the reminder's "Take now" opened the app; consumed by the nav host. */
    private val captureRequest: MutableState<String?> = mutableStateOf(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val graph = PillCheckApp.graph(this)
        captureRequest.value = intent?.getStringExtra(EXTRA_CAPTURE_EVENT_ID)

        setContent {
            PillCheckTheme {
                val role by produceState(initialValue = Role.UNSET) {
                    graph.settings.role.collect { value = it }
                }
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
                        role = role,
                        onboarded = onboarded,
                        initialCaptureEventId = captureRequest.value,
                        onCaptureHandled = { captureRequest.value = null },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // "Take now" tapped while the app is already open: still go straight to the camera.
        intent.getStringExtra(EXTRA_CAPTURE_EVENT_ID)?.let { captureRequest.value = it }
    }

    override fun onStart() {
        super.onStart()
        PillCheckApp.graph(this).relaySync.start(lifecycleScope)
    }

    override fun onStop() {
        PillCheckApp.graph(this).relaySync.stop()
        super.onStop()
    }

    companion object {
        const val EXTRA_CAPTURE_EVENT_ID = "captureEventId"

        fun captureIntent(context: Context, eventId: String): Intent =
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA_CAPTURE_EVENT_ID, eventId)
            }
    }
}

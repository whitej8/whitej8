package com.dosed

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dosed.data.settings.textSp
import com.dosed.ui.theme.DEFAULT_TEXT_SP
import kotlinx.coroutines.flow.map
import androidx.lifecycle.lifecycleScope
import com.dosed.ui.DosedNavHost
import com.dosed.ui.theme.DosedTheme
import kotlinx.coroutines.launch

/**
 * The only activity.
 *
 * Portrait, and it handles its own configuration changes (see the manifest): the phone rotates
 * with screen position even with rotation locked, and recreating the activity used to restart the
 * setup wizard from the beginning.
 *
 * Edge to edge, with every screen's insets applied in one place by `DosedScreen`, because the
 * previous build clipped a title under the status bar and that was found one screen at a time.
 */
class MainActivity : ComponentActivity() {

    private var openDoseEventId by mutableStateOf<Long?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        openDoseEventId = intent.doseEventId()
        val app = application as DosedApp
        val textSize = app.settings.settings.map { it.textSp }
        setContent {
            // The whole app's type ramp hangs off this one number, so it is read here, once,
            // above everything (user, 2026-12-07).
            val baseTextSp by textSize.collectAsState(initial = DEFAULT_TEXT_SP)
            DosedTheme(baseTextSp = baseTextSp) {
                val eventId = openDoseEventId
                DosedNavHost(
                    openDoseEventId = eventId,
                    onDoseOpened = { openDoseEventId = null },
                )
            }
        }
    }

    /**
     * Opening the app ends a hold for home.
     *
     * Somebody holding the phone with a dose waiting is somebody who can take it, so the waiting
     * stops and the alarm sounds now. **It does not close the dose**: a hold is a delay with a
     * condition rather than a timer, and opening the app satisfies the condition and nothing
     * else. Clearing a dose is still I DOSED, and putting it off again is still the delay
     * (user, 2026-12-04).
     */
    override fun onResume() {
        super.onResume()
        val app = application as DosedApp
        lifecycleScope.launch {
            app.home.openedTheApp()
            app.coordinator.tick()
        }
    }

    /** Take now, on an alarm that is already showing: single task, so this is how it arrives. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.doseEventId()?.let { openDoseEventId = it }
    }

    private fun Intent.doseEventId(): Long? =
        getLongExtra(EXTRA_DOSE_EVENT_ID, -1L).takeIf { it >= 0 }

    companion object {
        const val EXTRA_DOSE_EVENT_ID = "doseEventId"
    }
}

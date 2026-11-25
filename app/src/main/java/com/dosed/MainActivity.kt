package com.dosed

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.dosed.ui.DosedNavHost
import com.dosed.ui.theme.DosedTheme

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
        setContent {
            DosedTheme {
                val eventId = openDoseEventId
                DosedNavHost(
                    openDoseEventId = eventId,
                    onDoseOpened = { openDoseEventId = null },
                )
            }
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

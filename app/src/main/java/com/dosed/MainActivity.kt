package com.dosed

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import com.dosed.data.settings.SettingsStore
import com.dosed.data.settings.textSp
import com.dosed.ui.theme.DEFAULT_TEXT_SP
import com.dosed.ui.theme.TEXT_SIZE_RANGE
import kotlinx.coroutines.flow.map
import androidx.lifecycle.lifecycleScope
import com.dosed.ui.DosedNavHost
import com.dosed.ui.theme.DosedTheme
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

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
            // Mid-pinch the size is held here rather than in the settings, so the screen can
            // follow the fingers without a write and a flow round trip per frame.
            var pinching by remember { mutableStateOf<Int?>(null) }
            val showing = pinching ?: baseTextSp
            DosedTheme(baseTextSp = showing) {
                val eventId = openDoseEventId
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pinchToSize(
                            from = { showing },
                            onPinch = { pinching = it },
                            onLetGo = { settled ->
                                pinching = null
                                lifecycleScope.launch {
                                    (application as DosedApp).settings.setInt(
                                        SettingsStore.IntSetting.TEXT_SIZE,
                                        settled,
                                    )
                                }
                            },
                        ),
                ) {
                    DosedNavHost(
                        openDoseEventId = eventId,
                        onDoseOpened = { openDoseEventId = null },
                    )
                }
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

/**
 * Two fingers anywhere in the app set the size of its text.
 *
 * It replaces the slider that used to sit at the foot of the first screen. A slider is a control
 * to find and work before the app has done anything, and somebody who needs bigger text has to
 * read the screen to find it; pinching is the gesture every phone already answers to, and it
 * works on whatever screen is in front of them when they notice the text is too small
 * (user, 2026-12-09).
 *
 * It watches on the initial pass, before anything on the screen sees the event, but it takes
 * nothing until a second finger is down. One finger behaves exactly as it did: lists scroll,
 * buttons press, nothing underneath knows this is here.
 */
private fun Modifier.pinchToSize(
    from: () -> Int,
    onPinch: (Int) -> Unit,
    onLetGo: (Int) -> Unit,
): Modifier = pointerInput(Unit) {
    awaitEachGesture {
        awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
        var started = 0
        var zoom = 1f
        var pinching = false
        do {
            val event = awaitPointerEvent(PointerEventPass.Initial)
            if (event.changes.count { it.pressed } >= 2) {
                if (!pinching) {
                    pinching = true
                    started = from()
                    zoom = 1f
                }
                zoom *= event.calculateZoom()
                onPinch((started * zoom).roundToInt().coerceIn(TEXT_SIZE_RANGE))
                event.changes.forEach { it.consume() }
            }
        } while (event.changes.any { it.pressed })
        // Written once, on letting go: every screen in the app re-reads this number.
        if (pinching) onLetGo((started * zoom).roundToInt().coerceIn(TEXT_SIZE_RANGE))
    }
}

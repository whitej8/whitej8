package com.dosed

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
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

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            DosedTheme {
                DosedNavHost()
            }
        }
    }
}

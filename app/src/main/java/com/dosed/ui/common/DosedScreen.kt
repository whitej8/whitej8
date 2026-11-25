package com.dosed.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/**
 * Every screen's frame, and the only place the window insets are dealt with.
 *
 * The previous build clipped a screen title under the status bar, and the lesson recorded against
 * it was that insets get applied everywhere rather than discovered one screen at a time (SPEC.md
 * section 7). So there is one frame, it calls [safeDrawingPadding], and a screen that wants the
 * status bar area has to say so by not using this.
 *
 * [scrollable] is on by default for the same reason: a screen taller than the viewport that
 * cannot scroll loses whatever is past the bottom, and which screens those are depends on the
 * phone rather than on the design.
 */
@Composable
fun DosedScreen(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    /** The hamburger at the top left of Today, which is the one way in to everything else. */
    menu: (() -> Unit)? = null,
    scrollable: Boolean = true,
    content: @Composable () -> Unit,
) {
    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
                if (menu != null) {
                    IconButton(onClick = menu) {
                        Icon(Icons.Filled.Menu, contentDescription = "Menu")
                    }
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.padding(
                        start = if (onBack == null && menu == null) 12.dp else 4.dp,
                        top = 8.dp,
                        bottom = 8.dp,
                        end = 12.dp,
                    ),
                )
            }

            // weight(1f) so the body gets the height that is left rather than the height it
            // wants: without it a long screen measures past the bottom of the window instead of
            // scrolling inside it.
            val body = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 16.dp)
                .let { if (scrollable) it.verticalScroll(rememberScrollState()) else it }

            Column(modifier = body, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                content()
            }
        }
    }
}

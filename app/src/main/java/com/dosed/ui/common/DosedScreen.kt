package com.dosed.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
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
 *
 * The hamburger is at the **top right**, where a thumb is, and the title keeps the left edge to
 * itself so that nothing competes with it.
 */
@Composable
fun DosedScreen(
    title: String,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
    menu: (() -> Unit)? = null,
    scrollable: Boolean = true,
    content: @Composable () -> Unit,
) {
    Surface(modifier = modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().safeDrawingPadding()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 8.dp, top = 10.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (onBack != null) {
                    IconButton(onClick = onBack, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                    Spacer(Modifier.size(4.dp))
                }
                Text(
                    text = title,
                    style = MaterialTheme.typography.headlineLarge,
                    modifier = Modifier.weight(1f),
                )
                if (menu != null) {
                    IconButton(onClick = menu, modifier = Modifier.size(48.dp)) {
                        Icon(Icons.Filled.Menu, contentDescription = "Menu")
                    }
                }
            }

            // weight(1f) so the body gets the height that is left rather than the height it
            // wants: without it a long screen measures past the bottom of the window instead of
            // scrolling inside it.
            val body = Modifier
                .fillMaxWidth()
                .weight(1f)
                .padding(horizontal = 20.dp)
                .let { if (scrollable) it.verticalScroll(rememberScrollState()) else it }

            Column(modifier = body, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                content()
                // Nothing ever ends flush with the navigation bar.
                Spacer(Modifier.height(16.dp))
            }
        }
    }
}

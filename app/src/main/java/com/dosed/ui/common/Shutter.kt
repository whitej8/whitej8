package com.dosed.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/**
 * The camera shutter: a white ring round a white disc, where every camera app puts it.
 *
 * **It takes the picture.** Not a flag for something else to notice and act on later, and not a
 * labelled button that asks the automatic path nicely: a press goes straight to the capture
 * (user, 2026-12-05). The one control that exists for when the automatic path is not working
 * cannot be routed through the automatic path, and it cannot look like an ordinary button when
 * what it does is take a photograph.
 *
 * **It overrides every gate.** Light, contents, stillness: none of them is consulted. Somebody
 * looking at their own pills and their own coin has better eyes for the frame than the
 * segmenter does, and the gate is a help, never a cage (user, 2026-12-04, 2026-12-05).
 */
@Composable
fun Shutter(enabled: Boolean = true, onClick: () -> Unit) {
    val alpha = if (enabled) 1f else 0.35f
    Box(
        modifier = Modifier
            .size(74.dp)
            .clip(CircleShape)
            .border(3.dp, Color.White.copy(alpha = alpha), CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = "Take the photo" },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .size(58.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = alpha)),
        )
    }
}

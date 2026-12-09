package com.dosed.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.dosed.vision.SizeReference

/**
 * Which ruler is going under the camera, asked on the way to it.
 *
 * It is not a setting (user, 2026-12-04). A setting is chosen once, in another part of the app,
 * and then forgotten: somebody who picked "quarter" in March and reaches for a card in April gets
 * a camera that will not fire and a screen that cannot say why. So it is asked on the screen
 * immediately before the camera, where the thing being named is in the person's hand.
 *
 * A card needs no telling, since every card of the usual shape is 85.60 mm long. A coin does: a
 * quarter, a dime, a nickel and a penny are 24.26, 17.91, 21.21 and 19.05 mm, and the whole reason
 * a ruler is in the frame is that nothing in the frame has a known size yet, so no photograph can
 * say which one is lying there (SPEC.md section 5).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SizeReferencePicker(
    selected: SizeReference?,
    question: String = "What are you using for size reference?",
    /** White over the camera, where the screen's own ink would be dark navy on black. */
    textColor: Color? = null,
    onPick: (SizeReference) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            text = question,
            style = MaterialTheme.typography.bodyLarge,
            color = textColor ?: Color.Unspecified,
        )
        Spacer(Modifier.height(4.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            // Buttons, because they are buttons. They were filter chips, which are drawn as
            // outlines a hair wider than the word in them, and nobody could tell they were
            // meant to be pressed (user, 2026-12-07). The one that is chosen is filled in; the
            // rest carry a border heavy enough to read as a control on its own.
            SizeReference.entries.forEach { option ->
                val picked = selected == option
                val label: @Composable () -> Unit = {
                    Text(option.choice, style = MaterialTheme.typography.titleMedium)
                }
                if (picked) {
                    Button(
                        onClick = { onPick(option) },
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.heightIn(min = 52.dp),
                    ) { label() }
                } else {
                    OutlinedButton(
                        onClick = { onPick(option) },
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(2.dp, MaterialTheme.colorScheme.primary),
                        modifier = Modifier.heightIn(min = 52.dp),
                    ) { label() }
                }
            }
        }
        Text(
            text = "Card means any card the size of a bank card, expired or not. A coin has to " +
                "be named: a quarter, a dime, a nickel and a penny are all different sizes, and " +
                "a photo with no ruler in it cannot tell me which one is lying there.",
            style = MaterialTheme.typography.bodySmall,
            color = textColor?.copy(alpha = 0.85f) ?: MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

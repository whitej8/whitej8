package com.dosed.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
    onPick: (SizeReference) -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Text(question, style = MaterialTheme.typography.bodyLarge)
        Spacer(Modifier.height(4.dp))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SizeReference.entries.forEach { option ->
                FilterChip(
                    selected = selected == option,
                    onClick = { onPick(option) },
                    label = { Text(option.choice) },
                )
            }
        }
        Text(
            text = "A coin has to be named. A quarter, a dime, a nickel and a penny are all " +
                "different sizes, and a photo with no ruler in it cannot tell me which one is " +
                "lying there.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

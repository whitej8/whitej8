package com.dosed.ui.screens

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.dosed.ui.common.DosedScreen

/**
 * The destinations that are not built yet.
 *
 * Each one says so in the first line, in plain words, and then what it will be. It does not quote
 * the specification at the person using the app: a screen that describes itself instead of doing
 * anything is the thing this build is most at risk of accumulating, and it should at least be
 * honest about which it is.
 */
@Composable
private fun Placeholder(title: String, coming: String, onBack: () -> Unit) {
    DosedScreen(title = title, onBack = onBack) {
        Text(
            text = "Not built yet.",
            style = MaterialTheme.typography.titleMedium,
        )
        Text(
            text = coming,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

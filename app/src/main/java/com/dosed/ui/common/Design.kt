package com.dosed.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.dosed.ui.theme.DosedColors
import com.dosed.ui.theme.LocalDosedColors

/** The palette Material has no slot for. Short name, because every screen reads it. */
@Composable
fun dosed(): DosedColors = LocalDosedColors.current

/**
 * The parts every screen is built from.
 *
 * They exist so that one decision about contrast, hit size or wording is made once. The previous
 * build drew each screen on its own and ended up with three sizes of the same row and text small
 * enough to be unreadable (SPEC.md section 14).
 */

/** A group heading. Uppercase, spaced, and never the smallest thing on the screen. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Spacer(Modifier.height(6.dp))
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall,
        color = dosed().muted,
        modifier = modifier,
    )
}

/** The indigo card. One per screen at most: it is what the eye is meant to land on. */
@Composable
fun HeroCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = dosed().hero,
        shape = MaterialTheme.shapes.large,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(start = 18.dp, top = 18.dp, end = 18.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
            content = content,
        )
    }
}

/** A plain card: a bordered box for things to read. */
@Composable
fun QuietCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, dosed().line),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            content = content,
        )
    }
}

enum class BannerKind { Warn, Danger, Info }

/**
 * Something that needs doing, with the doing attached.
 *
 * A banner without its own fix is a dead end, and the lesson from the previous build was that a
 * revoked permission reported without a way to grant it is worse than no report at all: it tells
 * somebody their app is broken and leaves them there (SPEC.md section 9). So the action is part of
 * the banner rather than something to go and find.
 */
@Composable
fun Banner(
    kind: BannerKind,
    text: String,
    modifier: Modifier = Modifier,
    detail: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = dosed()
    val background = when (kind) {
        BannerKind.Warn -> colors.warnBackground
        BannerKind.Danger -> colors.dangerBackground
        BannerKind.Info -> colors.infoBackground
    }
    val edge = when (kind) {
        BannerKind.Warn -> colors.warnEdge
        BannerKind.Danger -> colors.dangerEdge
        BannerKind.Info -> MaterialTheme.colorScheme.primary
    }
    val onColor = when (kind) {
        BannerKind.Warn -> colors.onWarn
        BannerKind.Danger -> colors.onDanger
        BannerKind.Info -> colors.onInfo
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.medium)
            .background(background)
            .padding(start = 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // The left edge carries the colour, so the kind of thing this is survives being read fast.
        Box(Modifier.width(4.dp).heightIn(min = 56.dp).background(edge))
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(start = 14.dp, top = 12.dp, bottom = 12.dp, end = 10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = onColor)
            detail?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = onColor) }
        }
        if (actionLabel != null && onAction != null) {
            Button(
                onClick = onAction,
                shape = MaterialTheme.shapes.small,
                colors = ButtonDefaults.buttonColors(containerColor = edge, contentColor = Color.White),
                modifier = Modifier.padding(end = 12.dp).heightIn(min = 48.dp),
            ) { Text(actionLabel, style = MaterialTheme.typography.labelMedium) }
        }
    }
}

/** A row that goes somewhere. The chevron is the only thing that says so. */
@Composable
fun NavRow(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    trailing: String? = null,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(MaterialTheme.shapes.small)
            .clickable(onClick = onClick)
            .heightIn(min = 60.dp)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            detail?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = dosed().muted)
            }
        }
        trailing?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = dosed().muted,
                modifier = Modifier.padding(end = 8.dp),
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = dosed().muted,
        )
    }
}

/** The hairline between rows. Light enough to be a line, dark enough to be seen. */
@Composable
fun HairLine(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxWidth().height(1.dp).background(dosed().line))
}

/**
 * The one thing to do on a screen. Tall, full width, and never beside anything else.
 *
 * The height is a minimum rather than a fixed figure, so a button set in a larger style grows to
 * fit its label instead of clipping it.
 */
@Composable
fun PrimaryButton(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    style: TextStyle? = null,
    onClick: () -> Unit,
) {
    PrimaryButtonContent(modifier = modifier, enabled = enabled, onClick = onClick) {
        Text(label, style = style ?: MaterialTheme.typography.titleMedium)
    }
}

/** The same button, for a label that is drawn rather than written. */
@Composable
fun PrimaryButtonContent(
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
        modifier = modifier.fillMaxWidth().heightIn(min = 58.dp),
        content = content,
    )
}

/** The other thing to do, when there are two. Outlined, same height, same width. */
@Composable
fun QuietButton(
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary),
        modifier = modifier.fillMaxWidth().height(58.dp),
    ) { Text(label, style = MaterialTheme.typography.titleMedium) }
}

/**
 * A number, with minus and plus either side of it.
 *
 * The buttons are 48dp, which is the smallest thing anywhere in the app that has to be hit, and
 * the value between them is the size of body text rather than smaller.
 */
@Composable
fun Stepper(
    value: String,
    onDecrease: () -> Unit,
    onIncrease: () -> Unit,
    modifier: Modifier = Modifier,
    decreaseLabel: String = "Less",
    increaseLabel: String = "More",
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onDecrease, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Filled.Remove, contentDescription = decreaseLabel)
        }
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            textAlign = TextAlign.Center,
            modifier = Modifier.width(78.dp),
        )
        IconButton(onClick = onIncrease, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Filled.Add, contentDescription = increaseLabel)
        }
    }
}

/** The Dosed tick: the mark the app uses for a dose that has been taken. */
@Composable
fun DosedTick(modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.primary) {
    Icon(Icons.Filled.Check, contentDescription = null, tint = tint, modifier = modifier.size(18.dp))
}

/** Two buttons on one row, where both are the same weight. Used only where neither leads. */
@Composable
fun ButtonRow(content: @Composable RowScope.() -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        content = content,
    )
}

package app.glacier.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.outlined.Android
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.Placeholder
import androidx.compose.ui.text.PlaceholderVerticalAlign
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import app.glacier.data.BadgePosition
import kotlin.math.roundToInt

/**
 * What every home tile shares: sizes, colors, the text measurer and the vector icons, built once
 * per screen instead of once per tile.
 */
@Stable
class TileStyle internal constructor(
    private val measurer: TextMeasurer,
    private val textStyle: androidx.compose.ui.text.TextStyle,
    private val lines: Int,
    private val textWidth: Int,
    /** Whether a frozen app's snowflake goes before its name (else on the icon). */
    val markOnLabel: Boolean,
    /** The full height of a tile, row spacing included. */
    val height: Dp,
    internal val padTop: Float,
    internal val padSide: Float,
    internal val icon: Float,
    internal val textTop: Float,
    internal val corner: CornerRadius,
    internal val badgeBorder: Float,
    internal val snowflakeOnLabel: Painter,
    internal val snowflakeOnBadge: Painter,
    internal val placeholderIcon: Painter,
    internal val colors: TileColors,
) {
    /** Lays out a tile's name; called while the tile is composed, mostly ahead of time while scrolling. */
    fun layoutLabel(label: String, mark: Boolean): TextLayoutResult = measurer.measure(
        text = AnnotatedString(if (mark) "$MARK $label" else label),
        style = textStyle,
        overflow = TextOverflow.Ellipsis,
        maxLines = lines,
        placeholders = if (mark) markPlaceholder else emptyList(),
        constraints = Constraints.fixedWidth(textWidth),
    )

    private companion object {
        const val MARK = "❄"
        val markPlaceholder = listOf(
            AnnotatedString.Range(
                Placeholder(1.1.em, 1.1.em, PlaceholderVerticalAlign.Center), 0, MARK.length,
            ),
        )
    }
}

class TileColors(
    val mark: ColorFilter,
    val badge: androidx.compose.ui.graphics.Color,
    val badgeBorder: androidx.compose.ui.graphics.Color,
    val badgeIcon: ColorFilter,
    val placeholder: ColorFilter,
    val dragging: androidx.compose.ui.graphics.Color,
    val pressed: androidx.compose.ui.graphics.Color,
)

/** Greyscale for a disabled shortcut's icon. */
private val greyscale = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

@Composable
fun rememberTileStyle(
    cellWidth: Dp,
    iconSize: Dp,
    twoLineLabel: Boolean,
    rowSpacing: Dp,
    badgePosition: BadgePosition,
): TileStyle {
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val scheme = MaterialTheme.colorScheme
    val background = screenBackground
    val typography = MaterialTheme.typography
    val snowflakeOnLabel = rememberVectorPainter(Icons.Filled.AcUnit)
    val snowflakeOnBadge = rememberVectorPainter(Icons.Filled.AcUnit)
    val placeholderIcon = rememberVectorPainter(Icons.Outlined.Android)
    return remember(density, measurer, scheme, background, typography, cellWidth, iconSize, twoLineLabel, rowSpacing, badgePosition) {
        with(density) {
            val lines = if (twoLineLabel) 2 else 1
            val textStyle = typography.labelMedium.copy(color = scheme.onSurface, textAlign = TextAlign.Center)
            val padSide = 4.dp.toPx()
            val textWidth = (cellWidth.toPx() - 2 * padSide).roundToInt().coerceAtLeast(1)
            // Every tile is as tall as [lines] lines of text, whatever its name.
            val labelHeight = measurer.measure(
                AnnotatedString(List(lines) { "H" }.joinToString("\n")), textStyle,
            ).size.height
            val padTop = (rowSpacing / 2).toPx()
            val textTop = padTop + iconSize.toPx() + 6.dp.toPx()
            TileStyle(
                measurer = measurer,
                textStyle = textStyle,
                lines = lines,
                textWidth = textWidth,
                markOnLabel = badgePosition == BadgePosition.LABEL,
                height = (textTop + labelHeight + padTop).toDp(),
                padTop = padTop,
                padSide = padSide,
                icon = iconSize.toPx(),
                textTop = textTop,
                corner = CornerRadius(16.dp.toPx()),
                badgeBorder = 1.5.dp.toPx(),
                snowflakeOnLabel = snowflakeOnLabel,
                snowflakeOnBadge = snowflakeOnBadge,
                placeholderIcon = placeholderIcon,
                colors = TileColors(
                    mark = ColorFilter.tint(scheme.primary),
                    badge = scheme.primaryContainer,
                    badgeBorder = background,
                    badgeIcon = ColorFilter.tint(scheme.onPrimaryContainer),
                    placeholder = ColorFilter.tint(scheme.outline),
                    dragging = scheme.surfaceContainerHighest,
                    pressed = scheme.onSurface.copy(alpha = 0.1f),
                ),
            )
        }
    }
}

/**
 * An icon with its name below, as on a launcher: one node that draws everything (icon, frozen
 * badge or mark, name, press and drag background), so a tile scrolled into view costs little to
 * compose, lay out and draw.
 *
 * [frozen] shows the snowflake (on the icon or before the name, per [TileStyle.markOnLabel]);
 * [enabled] false greys the tile out (a shortcut whose disable condition holds).
 */
@Composable
fun HomeTile(
    label: String,
    icon: ImageBitmap?,
    frozen: Boolean,
    enabled: Boolean,
    dragging: Boolean,
    pressed: () -> Boolean,
    style: TileStyle,
) {
    val markOnLabel = frozen && style.markOnLabel
    val text = remember(label, markOnLabel, style) { style.layoutLabel(label, markOnLabel) }
    Spacer(
        Modifier
            .fillMaxWidth()
            .height(style.height)
            .semantics { contentDescription = if (frozen) "$label（凍結中）" else label }
            .drawBehind {
                drawTile(style, text, icon, badge = frozen && !markOnLabel, enabled, dragging, pressed())
            },
    )
}

private fun DrawScope.drawTile(
    style: TileStyle,
    text: TextLayoutResult,
    icon: ImageBitmap?,
    badge: Boolean,
    enabled: Boolean,
    dragging: Boolean,
    pressed: Boolean,
) {
    val colors = style.colors
    when {
        dragging -> drawRoundRect(colors.dragging, cornerRadius = style.corner)
        pressed -> drawRoundRect(colors.pressed, cornerRadius = style.corner)
    }
    val alpha = if (enabled) 1f else 0.38f
    val size = style.icon
    val left = (this.size.width - size) / 2
    val top = style.padTop
    if (icon != null) {
        drawImage(
            icon,
            srcSize = IntSize(icon.width, icon.height),
            dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
            dstSize = IntSize(size.roundToInt(), size.roundToInt()),
            alpha = alpha,
            colorFilter = if (enabled) null else greyscale,
        )
    } else {
        val inset = size / 6
        translate(left + inset, top + inset) {
            with(style.placeholderIcon) { draw(Size(size - 2 * inset, size - 2 * inset), alpha, colors.placeholder) }
        }
    }
    if (badge) {
        val d = size * 0.42f
        val center = Offset(left + size - d / 2, top + size - d / 2)
        drawCircle(colors.badge, radius = d / 2, center = center)
        drawCircle(colors.badgeBorder, radius = d / 2 - style.badgeBorder / 2, center = center, style = Stroke(style.badgeBorder))
        val s = d * 0.68f
        translate(center.x - s / 2, center.y - s / 2) {
            with(style.snowflakeOnBadge) { draw(Size(s, s), colorFilter = colors.badgeIcon) }
        }
    }
    val textLeft = (this.size.width - text.size.width) / 2
    drawText(text, topLeft = Offset(textLeft, style.textTop), alpha = alpha)
    text.placeholderRects.firstOrNull()?.let { r ->
        translate(textLeft + r.left, style.textTop + r.top) {
            with(style.snowflakeOnLabel) { draw(r.size, alpha, colors.mark) }
        }
    }
}

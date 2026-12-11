package dev.caio.claudewatch

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/**
 * True black, warm off-white, one amber accent, thin lines. Same palette as the watch face.
 *
 * Text meant to be read uses [Chalk], [Chalk2], [Dim], [Amber] or [Ember]: each is at least
 * 4.5:1 against black (see `InkContrastTest`). [Faint], [Line] and [Rule] are for drawing only.
 */
object Ink {
    val Black = Color(0xFF000000)
    val Chalk = Color(0xFFF4F1EA)
    val Chalk2 = Color(0xFFB9B7C9)
    val Dim = Color(0xFF8F93A8)
    val Faint = Color(0xFF5D6072)
    val Line = Color(0xFF1D1F2A)
    val Rule = Color(0xFF3A3320)
    val Amber = Color(0xFFFFB21E)
    val AmberInk = Color(0xFF2A1600)
    val Ember = Color(0xFFD0704C)

    /** Colours that may carry text on [Black]. */
    val Readable = listOf(Chalk, Chalk2, Dim, Amber, Ember)
}

/** WCAG contrast ratio between two opaque colours, from 1 to 21. */
fun contrastRatio(a: Color, b: Color): Float {
    val first = a.luminance()
    val second = b.luminance()
    return (maxOf(first, second) + 0.05f) / (minOf(first, second) + 0.05f)
}

object Type {
    /** Cormorant: titles, in italic. */
    val Serif = FontFamily(
        Font(R.font.cormorant, FontWeight.Normal, FontStyle.Normal),
        Font(R.font.cormorant_italic, FontWeight.Normal, FontStyle.Italic),
    )

    /** JetBrains Mono: everything technical. */
    val Mono = FontFamily(Font(R.font.jetbrains_mono, FontWeight.Normal))
}

private fun serifStyle(size: TextUnit, color: Color, italic: Boolean, align: TextAlign) = TextStyle(
    color = color,
    fontFamily = Type.Serif,
    fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
    fontSize = size,
    lineHeight = size * 1.12f,
    textAlign = align,
    // Balanced lines: no word left alone on the last one.
    lineBreak = LineBreak.Heading,
)

/** A title or a line of prose in the serif face. */
@Composable
fun Serif(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 21.sp,
    color: Color = Ink.Chalk,
    italic: Boolean = true,
    maxLines: Int = 1,
    align: TextAlign = TextAlign.Start,
) {
    BasicText(
        text = text,
        modifier = modifier,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        style = serifStyle(size, color, italic, align),
    )
}

/**
 * A session's title, centred, on at most [maxLines] lines no wider than [maxWidth]. A title that
 * does not fit is cut after a whole word ([fitWords]), never inside one.
 */
@Composable
fun Title(
    text: String,
    maxWidth: Dp,
    modifier: Modifier = Modifier,
    size: TextUnit = 21.sp,
    color: Color = Ink.Chalk,
    maxLines: Int = 2,
) {
    val measurer = rememberTextMeasurer()
    val style = serifStyle(size, color, italic = true, align = TextAlign.Center)
    val widthPx = with(LocalDensity.current) { maxWidth.roundToPx() }
    val shown = remember(text, widthPx, style, maxLines) {
        fitWords(text) { candidate ->
            val laid = measurer.measure(candidate, style, constraints = Constraints(maxWidth = widthPx))
            laid.lineCount <= maxLines && !laid.didOverflowWidth
        }
    }
    BasicText(
        text = shown,
        modifier = modifier.widthIn(max = maxWidth),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        style = style,
    )
}

/**
 * Running text for a [RoundColumn], one item per line so that each line can follow the rim. The
 * lines are broken for [width]; past [maxLines] the text ends with an ellipsis.
 */
@Composable
fun ProseLines(
    text: String,
    width: Dp,
    size: TextUnit = 17.sp,
    color: Color = Ink.Chalk2,
    italic: Boolean = false,
    maxLines: Int = 60,
) {
    val measurer = rememberTextMeasurer()
    val style = serifStyle(size, color, italic, TextAlign.Center).copy(lineBreak = LineBreak.Paragraph)
    val widthPx = with(LocalDensity.current) { width.roundToPx() }
    val lines = remember(text, widthPx, style, maxLines) {
        val laid = measurer.measure(text, style, constraints = Constraints(maxWidth = widthPx))
        val all = (0 until laid.lineCount).map { text.substring(laid.getLineStart(it), laid.getLineEnd(it, visibleEnd = true)) }
        if (all.size <= maxLines) all else all.take(maxLines - 1) + "…"
    }
    for (line in lines) {
        // An empty line is the gap between two paragraphs: half a line is enough of it.
        if (line.isBlank()) {
            Spacer(Modifier.height(with(LocalDensity.current) { (size * 0.5f).toDp() }))
        } else {
            BasicText(text = line, maxLines = 1, softWrap = false, style = style)
        }
    }
}

/** A technical line in the mono face. */
@Composable
fun Mono(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    size: TextUnit = 11.sp,
    color: Color = Ink.Dim,
    maxLines: Int = 1,
    align: TextAlign = TextAlign.Start,
    bold: Boolean = false,
) {
    BasicText(
        text = text,
        modifier = modifier,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(
            color = color,
            fontFamily = Type.Mono,
            fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
            fontSize = size,
            lineHeight = size * 1.35f,
            letterSpacing = 0.02.em,
            textAlign = align,
            lineBreak = LineBreak.Heading,
        ),
    )
}

@Composable
fun Mono(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 11.sp,
    color: Color = Ink.Dim,
    maxLines: Int = 1,
    align: TextAlign = TextAlign.Start,
    bold: Boolean = false,
) = Mono(AnnotatedString(text), modifier, size, color, maxLines, align, bold)

/** Click without a ripple: the target dims while pressed, which reads better on black. */
fun Modifier.tap(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    this
        .alpha(if (pressed) 0.55f else 1f)
        .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
}

private val TargetShape = RoundedCornerShape(8.dp)

/**
 * Fades what scrolls into the top and bottom [height] of the viewport to black. Those are the
 * narrow ends of a round screen: a line passing through them would be cut by the rim, so it
 * dims away before it gets there. It also tells that there is more to scroll to.
 */
fun Modifier.edgeFade(height: Dp): Modifier = drawWithContent {
    drawContent()
    val h = height.toPx()
    drawRect(Brush.verticalGradient(listOf(Ink.Black, Color.Transparent), 0f, h), size = Size(size.width, h))
    drawRect(
        Brush.verticalGradient(listOf(Color.Transparent, Ink.Black), size.height - h, size.height),
        topLeft = Offset(0f, size.height - h),
        size = Size(size.width, h),
    )
}

/**
 * A touch target at least 48 dp tall (90 px on the watch). [primary] is the amber one; a screen
 * has at most one. [tight] is for two targets side by side, where the label needs the width.
 */
@Composable
fun Target(
    text: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    enabled: Boolean = true,
    tight: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        modifier = modifier
            .defaultMinSize(minHeight = 48.dp)
            .alpha(if (enabled) 1f else 0.4f)
            .clip(TargetShape)
            .then(if (primary) Modifier.background(Ink.Amber) else Modifier.border(1.dp, Ink.Rule, TargetShape))
            .tap(enabled, onClick)
            .padding(horizontal = if (tight) 3.dp else 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Mono(
            text = text,
            size = if (tight) 12.sp else 13.sp,
            color = if (primary) Ink.AmberInk else Ink.Chalk,
            bold = primary,
            align = TextAlign.Center,
        )
    }
}

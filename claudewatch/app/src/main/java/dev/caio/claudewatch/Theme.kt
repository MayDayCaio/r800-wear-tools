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
import androidx.compose.foundation.selection.toggleable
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
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.LineBreak
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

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

/**
 * Two faces. Radio Canada, a humanist sans with sturdy strokes and a width axis, carries every
 * word and figure; its digits are tabular by default. Atkinson Hyperlegible Mono is only for
 * what will run on the Mac (a command, a path), where 0/O and 1/l/I must not be confused.
 *
 * The watch is read at a glance at 300 dpi: nothing is set below 12 sp, and nothing below
 * weight 500.
 */
// Variable font axes are still an experimental API in Compose.
@OptIn(ExperimentalTextApi::class)
object Type {
    private val Weights = listOf(FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)

    /** Radio Canada at [width] percent of its normal width (75 to 100). */
    private fun radioCanada(width: Float) = FontFamily(
        Weights.map { weight ->
            Font(
                R.font.radio_canada_vf,
                weight,
                variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight), FontVariation.width(width)),
            )
        },
    )

    /** Titles: narrow, so that a session's title keeps its words on a round screen. */
    val Narrow = radioCanada(77f)

    /** Running text: a message from Claude, or one about to be sent. */
    val Prose = radioCanada(88f)

    /** Labels: a status, a project, a button. */
    val Sans = radioCanada(92f)

    /** Hints: a sentence in small type, at the full width, where the letters are most open. */
    val Wide = radioCanada(100f)

    val Mono = FontFamily(
        Weights.map { weight ->
            Font(
                R.font.atkinson_hyperlegible_mono_vf,
                weight,
                variationSettings = FontVariation.Settings(FontVariation.weight(weight.weight)),
            )
        },
    )

    /** The letters sit in the middle of their line, and the first and last lines get no less than the rest. */
    val Leading = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.None)

    /** What the user types: running text, sized like the rest of it. */
    val Input = TextStyle(
        fontFamily = Prose,
        fontWeight = FontWeight.Medium,
        fontSize = 15.sp,
        lineHeight = 18.6.sp,
        lineHeightStyle = Leading,
    )
}

/**
 * Gives a text the height its screen was composed for, whatever the metrics of its font:
 * [first] for one line and [step] for each further one, with the text in the middle of it.
 * The screens are fitted to a round display to the pixel, and a font's own ascent and descent
 * (which the first and the last line always keep) would otherwise move what sits around the text.
 */
private fun Modifier.lines(first: TextUnit, step: TextUnit): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val stepPx = ceil(step.toPx()).toInt()
    val count = max(1, (placeable.height.toFloat() / stepPx).roundToInt())
    val height = first.toPx().roundToInt() + (count - 1) * stepPx
    layout(placeable.width, height) { placeable.place(0, (height - placeable.height) / 2) }
}

/** A heading's first line is a little taller than its leading: that is the air around a headline. */
private fun Modifier.headingLines(line: TextUnit) = lines(first = line * 1.075f, step = line)

/** A label's first line is a little shorter than its leading, so a single label sits close to its neighbours. */
private fun Modifier.labelLines(line: TextUnit) = lines(first = line * 0.978f, step = line)

private fun headingStyle(size: TextUnit, line: TextUnit, color: Color, weight: FontWeight, align: TextAlign) = TextStyle(
    color = color,
    fontFamily = Type.Narrow,
    fontWeight = weight,
    fontSize = size,
    lineHeight = line,
    lineHeightStyle = Type.Leading,
    textAlign = align,
    // Balanced lines: no word left alone on the last one.
    lineBreak = LineBreak.Heading,
)

/** A headline: the one thing a screen says. */
@Composable
fun Heading(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 19.sp,
    line: TextUnit = size * 1.235f,
    color: Color = Ink.Chalk,
    weight: FontWeight = FontWeight.SemiBold,
    maxLines: Int = 1,
    align: TextAlign = TextAlign.Start,
) {
    BasicText(
        text = text,
        modifier = modifier.headingLines(line),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        style = headingStyle(size, line, color, weight, align),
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
    size: TextUnit = 19.sp,
    line: TextUnit = size * 1.235f,
    color: Color = Ink.Chalk,
    weight: FontWeight = FontWeight.SemiBold,
    maxLines: Int = 2,
) {
    val measurer = rememberTextMeasurer()
    val style = headingStyle(size, line, color, weight, TextAlign.Center)
    val widthPx = with(LocalDensity.current) { maxWidth.roundToPx() }
    val shown = remember(text, widthPx, style, maxLines) {
        fitWords(text) { candidate ->
            val laid = measurer.measure(candidate, style, constraints = Constraints(maxWidth = widthPx))
            laid.lineCount <= maxLines && !laid.didOverflowWidth
        }
    }
    BasicText(
        text = shown,
        modifier = modifier.widthIn(max = maxWidth).headingLines(line),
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
    size: TextUnit = 15.sp,
    line: TextUnit = 20.3.sp,
    color: Color = Ink.Chalk2,
    weight: FontWeight = FontWeight.Medium,
    maxLines: Int = 60,
) {
    val measurer = rememberTextMeasurer()
    val style = TextStyle(
        color = color,
        fontFamily = Type.Prose,
        fontWeight = weight,
        fontSize = size,
        lineHeight = line,
        lineHeightStyle = Type.Leading,
        textAlign = TextAlign.Center,
        lineBreak = LineBreak.Paragraph,
    )
    val widthPx = with(LocalDensity.current) { width.roundToPx() }
    val lines = remember(text, widthPx, style, maxLines) {
        val laid = measurer.measure(text, style, constraints = Constraints(maxWidth = widthPx))
        val all = (0 until laid.lineCount).map { text.substring(laid.getLineStart(it), laid.getLineEnd(it, visibleEnd = true)) }
        if (all.size <= maxLines) all else all.take(maxLines - 1) + "…"
    }
    for (item in lines) {
        // An empty line is the gap between two paragraphs: half a line is enough of it.
        if (item.isBlank()) {
            Spacer(Modifier.height(with(LocalDensity.current) { (line * 0.41f).toDp() }))
        } else {
            BasicText(text = item, modifier = Modifier.lines(first = line, step = line), maxLines = 1, softWrap = false, style = style)
        }
    }
}

/**
 * A short line that names or qualifies something: a status, a project, a command to tap. Its
 * leading is tight: labels are one or two short lines between other things.
 */
@Composable
fun Label(
    text: String,
    modifier: Modifier = Modifier,
    size: TextUnit = 13.sp,
    line: TextUnit = size * 1.15f,
    color: Color = Ink.Dim,
    maxLines: Int = 1,
    align: TextAlign = TextAlign.Start,
    weight: FontWeight = FontWeight.SemiBold,
    family: FontFamily = Type.Sans,
) {
    BasicText(
        text = text,
        modifier = modifier.labelLines(line),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        style = labelStyle(size, line, color, align, weight, family),
    )
}

/** The style of a [Label], for whoever has to measure one before drawing it. */
fun labelStyle(
    size: TextUnit = 13.sp,
    line: TextUnit = size * 1.15f,
    color: Color = Ink.Dim,
    align: TextAlign = TextAlign.Start,
    weight: FontWeight = FontWeight.SemiBold,
    family: FontFamily = Type.Sans,
): TextStyle = TextStyle(
    color = color,
    fontFamily = family,
    fontWeight = weight,
    fontSize = size,
    lineHeight = line,
    lineHeightStyle = Type.Leading,
    letterSpacing = 0.01.em,
    textAlign = align,
    lineBreak = LineBreak.Heading,
)

private val HintLine = 14.85.sp

/**
 * A sentence that says what to do next, on up to [maxLines] centred lines. Its line is as tall
 * as a [Label]'s, so the two can stand in for one another.
 */
@Composable
fun Hint(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Ink.Dim,
    maxLines: Int = 3,
) {
    BasicText(
        text = text,
        modifier = modifier.labelLines(HintLine),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(
            color = color,
            fontFamily = Type.Wide,
            fontWeight = FontWeight.Medium,
            fontSize = 14.sp,
            lineHeight = HintLine,
            lineHeightStyle = Type.Leading,
            textAlign = TextAlign.Center,
            lineBreak = LineBreak.Heading,
        ),
    )
}

/** What a tool will run or touch on the Mac, letter by letter, in the mono face. */
@Composable
fun Code(
    text: AnnotatedString,
    modifier: Modifier = Modifier,
    size: TextUnit = 12.sp,
    line: TextUnit = size * 1.35f,
    color: Color = Ink.Chalk2,
    maxLines: Int = 1,
    align: TextAlign = TextAlign.Start,
) {
    BasicText(
        text = text,
        modifier = modifier.labelLines(line),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        style = TextStyle(
            color = color,
            fontFamily = Type.Mono,
            fontWeight = FontWeight.SemiBold,
            fontSize = size,
            lineHeight = line,
            lineHeightStyle = Type.Leading,
            textAlign = align,
            lineBreak = LineBreak.Heading,
        ),
    )
}

/** Click without a ripple: the target dims while pressed, which reads better on black. */
fun Modifier.tap(enabled: Boolean = true, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    this
        .alpha(if (pressed) 0.55f else 1f)
        .clickable(interactionSource = source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
}

/** [tap] for something that is on or off: a screen reader hears a switch and its state. */
fun Modifier.toggle(on: Boolean, onChange: (Boolean) -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    this
        .alpha(if (pressed) 0.55f else 1f)
        .toggleable(value = on, interactionSource = source, indication = null, role = Role.Switch, onValueChange = onChange)
}

private val TargetShape = RoundedCornerShape(8.dp)

/** How much of a disabled target's fill or outline is left. Its label stays opaque, to be read. */
private const val DISABLED = 0.4f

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
            .clip(TargetShape)
            .then(
                if (primary) {
                    Modifier.background(Ink.Amber.copy(alpha = if (enabled) 1f else DISABLED))
                } else {
                    Modifier.border(1.dp, Ink.Rule.copy(alpha = if (enabled) 1f else DISABLED), TargetShape)
                },
            )
            .tap(enabled, onClick)
            .padding(horizontal = if (tight) 3.dp else 8.dp),
        contentAlignment = Alignment.Center,
    ) {
        Label(
            text = text,
            size = if (tight) 14.sp else 15.sp,
            // A disabled target dims its box, not its label: dark ink on a dimmed fill cannot be read.
            color = when {
                !enabled -> if (primary) Ink.Chalk2 else Ink.Dim
                primary -> Ink.AmberInk
                else -> Ink.Chalk
            },
            weight = if (primary) FontWeight.Bold else FontWeight.SemiBold,
            align = TextAlign.Center,
        )
    }
}

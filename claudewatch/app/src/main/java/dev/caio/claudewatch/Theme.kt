package dev.caio.claudewatch

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** True black, warm off-white, one amber accent, thin lines. Same palette as the watch face. */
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
    val Ember = Color(0xFFA05A40)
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
        style = TextStyle(
            color = color,
            fontFamily = Type.Serif,
            fontStyle = if (italic) FontStyle.Italic else FontStyle.Normal,
            fontSize = size,
            lineHeight = size * 1.12f,
            textAlign = align,
        ),
    )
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

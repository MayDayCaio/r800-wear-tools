package dev.caio.watchlauncher.style.tarjetas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.FirstBaseline
import androidx.compose.ui.layout.LastBaseline
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Text
import java.util.Locale
import kotlin.math.roundToInt

/** The faces a card can ever show: composed once, so a bezel click composes nothing. */
private fun rolesOf(card: Int): List<Role> = when (card) {
    // The folded first card is the clock, which is drawn by [TravellingClock] over both states.
    0 -> listOf(Role.OPEN)
    1 -> listOf(Role.OPEN, Role.HOME)
    2 -> listOf(Role.OPEN, Role.HOME, Role.PEEK)
    NOTICES_CARD -> listOf(Role.OPEN, Role.PEEK)
    else -> listOf(Role.PEEK)
}

/** Where the text of a compact face sits inside its band, top to bottom: for [edgeAlpha]. */
private fun inkSpan(card: Int, role: Role): Pair<Float, Float> = when {
    role == Role.CLOCK -> 12f to 42f
    role == Role.HOME && card == 1 -> 16f to 46f
    else -> 9f to 28f
}

/**
 * One card of the pile. Its box, opacity, corner and border follow [cardFrame] for the animated
 * [position]; they are read in the layout and draw phases only, so a card change recomposes
 * nothing. Its faces ([facesOf]) are laid out once at their resting size: the open face hangs
 * from the top of the card and scales with its width, a compact face rides its bottom edge.
 * Taps are handled by the screen in bands ([tapTarget]), not by the card.
 *
 * Until [warm] only the faces on screen are composed, so the first frame is not held up by
 * cards nobody has asked for yet.
 */
@Composable
internal fun StackCard(
    card: Int,
    position: State<Float>,
    warm: Boolean,
    overlay: (@Composable BoxScope.() -> Unit)? = null,
    face: @Composable BoxScope.(Role) -> Unit,
) {
    val onScreen by remember(card, position) {
        derivedStateOf { facesOf(card, position.value).let { setOf(it.first, it.second) } }
    }
    Box(
        Modifier
            .layout { measurable, constraints ->
                val frame = cardFrame(card, position.value)
                val placeable = measurable.measure(
                    Constraints.fixed(frame.width.dp.roundToPx(), frame.height.dp.roundToPx()),
                )
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.place(frame.left.dp.roundToPx(), frame.top.dp.roundToPx())
                }
            }
            .drawWithCache {
                val fill = Brush.verticalGradient(listOf(TarjetasColors.CardTop, TarjetasColors.CardBottom), 0f, size.height)
                val hair = 1.dp.toPx()
                val border = Stroke(hair)
                val halo = Stroke(GLOW_STEP.dp.toPx())
                onDrawBehind {
                    val frame = cardFrame(card, position.value)
                    if (frame.alpha <= 0f) return@onDrawBehind
                    val radius = CornerRadius(frame.corner.dp.toPx())
                    if (frame.focus > 0f) {
                        // The warm glow of the focused card, barely there: three rings fading
                        // out within 12 px, so it never reaches the track on the right.
                        for (ring in 0 until GLOW_RINGS) {
                            val out = (ring + 0.5f) * halo.width
                            val fade = 1f - ring / GLOW_RINGS.toFloat()
                            drawRoundRect(
                                color = TarjetasColors.Glow,
                                topLeft = Offset(-out, -out),
                                size = Size(size.width + 2 * out, size.height + 2 * out),
                                cornerRadius = CornerRadius(radius.x + out),
                                style = halo,
                                alpha = GLOW_ALPHA * frame.focus * fade * fade,
                            )
                        }
                    }
                    // Black first: a dim card is dim against black, whatever slides behind it.
                    drawRoundRect(Color.Black, cornerRadius = radius, alpha = (frame.alpha * 4f).coerceAtMost(1f))
                    drawRoundRect(fill, cornerRadius = radius, alpha = frame.alpha)
                    drawRoundRect(
                        color = lerp(TarjetasColors.CardBorder, TarjetasColors.FocusBorder, frame.focus),
                        topLeft = Offset(hair / 2f, hair / 2f),
                        size = Size(size.width - hair, size.height - hair),
                        cornerRadius = CornerRadius(radius.x - hair / 2f),
                        style = border,
                        alpha = (frame.alpha * 2f).coerceAtMost(1f),
                    )
                }
            }
            .clipToBounds(),
    ) {
        for (role in rolesOf(card)) {
            if (warm || role in onScreen) {
                key(role) {
                    if (role == Role.OPEN) OpenFace(card, position) { face(role) } else CompactFace(card, role, position) { face(role) }
                }
            }
        }
        overlay?.invoke(this)
    }
}

private const val GLOW_RINGS = 3
private const val GLOW_STEP = 4
private const val GLOW_ALPHA = 0.085f

private fun Faces.alphaOf(role: Role): Float = when (role) {
    first -> firstAlpha
    second -> secondAlpha
    else -> 0f
}

/**
 * The open face: always laid out at the resting size of the open card, scaled with the card's
 * width while it moves, and dissolved below [Faces.reveal] so no line is sliced by the card edge.
 */
@Composable
private fun OpenFace(card: Int, position: State<Float>, content: @Composable BoxScope.() -> Unit) {
    val width = faceWidth(card, Role.OPEN)
    val height = openHeight(card)
    Box(
        Modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(Constraints.fixed(width.dp.roundToPx(), height.dp.roundToPx()))
                layout(constraints.maxWidth, constraints.maxHeight) { placeable.place(0, 0) }
            }
            .graphicsLayer {
                val p = position.value
                val frame = cardFrame(card, p)
                val faces = facesOf(card, p)
                val scale = frame.width / width
                alpha = faces.alphaOf(Role.OPEN)
                scaleX = scale
                scaleY = scale
                transformOrigin = TransformOrigin(0f, 0f)
                // The dissolve needs its own buffer; at rest nothing is masked and none is made.
                compositingStrategy =
                    if (alpha > 0f && height * scale > faces.reveal + 0.5f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
            }
            .drawWithContent {
                drawContent()
                val p = position.value
                val scale = cardFrame(card, p).width / width
                val reveal = facesOf(card, p).reveal
                if (height * scale > reveal + 0.5f) {
                    val edge = (reveal / scale / height).coerceIn(0.001f, 1f)
                    val solid = ((reveal - REVEAL_FADE) / scale / height).coerceIn(0f, edge - 0.0005f)
                    drawRect(
                        Brush.verticalGradient(0f to Color.Black, solid to Color.Black, edge to Color.Transparent, 1f to Color.Transparent),
                        blendMode = BlendMode.DstIn,
                    )
                }
            },
        content = content,
    )
}

/**
 * A compact face (clock, home row, peek line): laid out at its resting size against the bottom
 * edge of the card, centred, and gone before its text would reach the rim of the round screen.
 */
@Composable
private fun CompactFace(card: Int, role: Role, position: State<Float>, content: @Composable BoxScope.() -> Unit) {
    val width = faceWidth(card, role)
    val band = bandOf(card, role)
    val ink = inkSpan(card, role)
    Box(
        Modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(Constraints.fixed(width.dp.roundToPx(), band.dp.roundToPx()))
                layout(constraints.maxWidth, constraints.maxHeight) {
                    placeable.place((constraints.maxWidth - placeable.width) / 2, constraints.maxHeight - placeable.height)
                }
            }
            .graphicsLayer {
                val p = position.value
                val top = cardFrame(card, p).bottom - band
                alpha = facesOf(card, p).alphaOf(role) * edgeAlpha(top + ink.first, top + ink.second)
            },
        content = content,
    )
}

// --- shared pieces ----------------------------------------------------------------------------

/** "● TIEMPO · Madrid": the first line of an open card. [trailing] sits at its right end. */
@Composable
private fun HeaderLine(label: String, type: TarjetasType, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.size(7.dp).drawBehind { drawCircle(TarjetasColors.Amber) })
        Text(
            label, Modifier.padding(start = 7.dp).weight(1f).lineBox(type.header),
            style = type.header, color = TarjetasColors.Amber, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        trailing()
    }
}

/** The one line of a peeking card: the same type wherever it peeks. */
@Composable
internal fun BoxScope.PeekLine(text: String, type: TarjetasType, color: Color = TarjetasColors.Peek) {
    FittingLine(
        listOf(text), type.peekSizes, color,
        Modifier.align(Alignment.TopCenter).padding(start = 10.dp, end = 10.dp, top = 10.dp), TextAlign.Center,
    )
}

/** An empty state composed as one block in the middle of what is left of the card. */
@Composable
private fun ColumnScope.EmptyBlock(title: String, note: String, noteColor: Color, type: TarjetasType, glyph: Glyph? = null) {
    Column(
        Modifier.fillMaxWidth().weight(1f).padding(bottom = 16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        glyph?.let { GlyphIcon(it, TarjetasColors.Muted, Modifier.padding(bottom = 6.dp).size(28.dp)) }
        Text(title, Modifier.lineBox(type.title), style = type.title, color = TarjetasColors.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
        FittingLine(listOf(note), type.noteRoomySizes, noteColor, Modifier.padding(top = 4.dp))
    }
}

/**
 * A line that says the first of [options] that fits its width: the full sentence when there
 * is room, a shorter one before anything is cut.
 */
@Composable
private fun FittingLine(options: List<String>, style: TextStyle, color: Color, modifier: Modifier = Modifier, textAlign: TextAlign = TextAlign.Start) =
    FittingLine(options, listOf(style), color, modifier, textAlign)

/**
 * The same, in the first of [styles] that holds it: every size is tried on a wording before the
 * next, shorter wording is. The styles share one line height, so the line does not move.
 */
@Composable
private fun FittingLine(options: List<String>, styles: List<TextStyle>, color: Color, modifier: Modifier = Modifier, textAlign: TextAlign = TextAlign.Start) {
    val candidates = remember(options, styles) { options.flatMap { option -> styles.map { option to it } } }
    var index by remember(candidates) { mutableIntStateOf(0) }
    val (text, style) = candidates[index.coerceAtMost(candidates.lastIndex)]
    Text(
        text, modifier.lineBox(style), style = style, color = color, maxLines = 1,
        overflow = TextOverflow.Ellipsis, textAlign = textAlign,
        onTextLayout = { if (it.hasVisualOverflow && index < candidates.lastIndex) index++ },
    )
}

/**
 * The sun on its line, as in the mock-up: a hairline from one end of the day (or night) to the
 * other, the part already spent in [color], a dot where the sun (or moon) is now and a tick at
 * the end, where it sets or rises.
 */
@Composable
private fun SunLine(progress: Float, color: Color, tick: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier.fillMaxWidth().height(16.dp).drawWithCache {
            val hair = 1.dp.toPx()
            val line = 1.5.dp.toPx()
            val ring = Stroke(hair)
            val pad = 2.dp.toPx()
            val y = size.height / 2f
            val end = size.width - pad
            onDrawBehind {
                val x = pad + (end - pad) * progress.coerceIn(0f, 1f)
                drawLine(TarjetasColors.BarTrack, Offset(pad, y), Offset(end, y), hair)
                drawLine(tick, Offset(end, y - 5.dp.toPx()), Offset(end, y + 5.dp.toPx()), line)
                drawLine(color, Offset(pad, y), Offset(x, y), line)
                drawCircle(color, 4.5.dp.toPx(), Offset(x, y))
                drawCircle(color, 7.5.dp.toPx(), Offset(x, y), alpha = 0.35f, style = ring)
            }
        },
    )
}

/** A quantity as a bar: 4 px, round ends, no handle (it is not a slider). An unknown
 * quantity draws nothing, not an empty track: that would read as zero. */
@Composable
private fun Bar(progress: Float?, color: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier.fillMaxWidth().height(4.dp).drawBehind {
            if (progress == null) return@drawBehind
            val y = size.height / 2f
            val r = size.height / 2f
            drawLine(TarjetasColors.BarTrack, Offset(r, y), Offset(size.width - r, y), size.height, StrokeCap.Round)
            if (progress > 0f) {
                drawLine(color, Offset(r, y), Offset(r + (size.width - 2 * r) * progress.coerceIn(0f, 1f), y), size.height, StrokeCap.Round)
            }
        },
    )
}

/** A filled dot of the given tone, or a ring when there is no state to colour. */
@Composable
private fun StateDot(color: Color, hollow: Boolean, modifier: Modifier = Modifier) {
    Spacer(
        modifier.size(7.dp).drawBehind {
            if (hollow) {
                drawCircle(color, size.minDimension / 2f - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))
            } else {
                drawCircle(color)
            }
        },
    )
}

/**
 * A figure with a smaller unit raised to the top of the figures ("62 %"), a hair apart: one
 * object, not two words.
 */
@Composable
private fun FigureWithUnit(number: String, unit: String, style: TextStyle, unitStyle: TextStyle, color: Color, modifier: Modifier = Modifier) {
    Layout(
        content = {
            Text(number, Modifier.lineBox(style), style = style, color = color, maxLines = 1, softWrap = false)
            Text(unit, Modifier.lineBox(unitStyle), style = unitStyle, color = color, maxLines = 1, softWrap = false)
        },
        modifier = modifier,
    ) { measurables, constraints ->
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val figure = measurables[0].measure(loose)
        val mark = measurables[1].measure(loose)
        val gap = (style.fontSize.toPx() * 0.07f).roundToInt()
        val baseline = figure[FirstBaseline]
        // Tops of the figures level: the unit's baseline is lifted by the difference in height.
        val lift = (style.fontSize.toPx() - unitStyle.fontSize.toPx()) * FIGURE_HEIGHT
        val y = if (baseline == AlignmentLine.Unspecified) 0 else (baseline - lift - mark[FirstBaseline]).roundToInt()
        val lines: Map<AlignmentLine, Int> = if (baseline == AlignmentLine.Unspecified) emptyMap() else mapOf(FirstBaseline to baseline, LastBaseline to baseline)
        layout(figure.width + gap + mark.width, figure.height, lines) {
            figure.place(0, 0)
            mark.place(figure.width + gap, y)
        }
    }
}

// --- now --------------------------------------------------------------------------------------

/** Width of the text of the first card: its 272 px less the side padding. */
private val NOW_TEXT_WIDTH = 236.dp

/** A long title steps down a size, then takes a second line; only then is it cut. */
@Composable
private fun rememberNowTitle(model: NowModel, type: TarjetasType): Fitted =
    if (type.large) {
        rememberFitted(model.title, NOW_TEXT_WIDTH, type.eventOneLineOnly)
    } else {
        rememberFitted(model.title, NOW_TEXT_WIDTH, type.eventSizes, type.eventTwoLines)
    }

/** With a two-line title, or large type, the clock gets a shorter line so the card still holds it all. */
private fun tightClock(title: Fitted, type: TarjetasType): Boolean = title.lines > 1 || type.large

/** Room left for the clock in the open card: padding above it and its line. */
private fun clockSlot(tight: Boolean, type: TarjetasType): Pair<Float, Float> =
    if (tight) 1f to type.clockTight.lineHeight.value else 3f to type.clock.lineHeight.value

@Composable
internal fun BoxScope.NowCard(model: NowModel, role: Role, type: TarjetasType) {
    if (role != Role.OPEN) return
    Column(Modifier.fillMaxSize().padding(start = 18.dp, end = 18.dp, top = NOW_TOP.dp)) {
        HeaderLine(model.date, type) {
            if (model.batteryLow) Spacer(Modifier.padding(start = 8.dp).size(6.dp).drawBehind { drawCircle(TarjetasColors.Warn) })
            // The placeholder is longer than any figure: at the large scale a size down, so the date beside it stays whole.
            val style = if (model.batteryKnown) type.header else if (type.large) type.note else type.noteLarge
            Text(
                model.battery, Modifier.padding(start = 6.dp).lineBox(style), style = style, maxLines = 1, softWrap = false,
                color = if (model.batteryLow) TarjetasColors.Warn else if (model.batteryKnown) TarjetasColors.Text else TarjetasColors.Muted,
            )
        }
        val title = rememberNowTitle(model, type)
        val tight = tightClock(title, type)
        // The clock itself is the [TravellingClock] drawn over this card: here is its place.
        val slot = clockSlot(tight, type)
        Spacer(Modifier.height((slot.first + slot.second).dp))
        Text(
            title.text, Modifier.padding(top = if (title.lines > 1) 2.dp else 0.dp).lineBox(title.style, title.lines), style = title.style,
            maxLines = title.lines, overflow = TextOverflow.Ellipsis,
            color = if (model.hasEvent) TarjetasColors.Text else TarjetasColors.Soft,
        )
        val detail = remember(model.strong, model.detail) {
            buildAnnotatedString {
                model.strong?.let {
                    withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(it) }
                    append(" · ")
                }
                append(model.detail)
            }
        }
        Text(
            detail, Modifier.padding(top = if (tight) 3.dp else 4.dp).lineBox(type.detail), style = type.detail, maxLines = 1, overflow = TextOverflow.Ellipsis,
            color = if (model.action != NowAction.NONE || model.soon) TarjetasColors.Amber else TarjetasColors.Bone,
        )
    }
}

private const val NOW_TOP = 13

/**
 * The time: one piece of type for the whole style. In the open first card it is the big clock;
 * when that card folds it shrinks into the chip above the open card and stays there, so the time
 * is on every screen and a bezel click never shows two clocks or none.
 */
@Composable
internal fun BoxScope.TravellingClock(model: NowModel, position: State<Float>, type: TarjetasType) {
    val tight = tightClock(rememberNowTitle(model, type), type)
    val slot = clockSlot(tight, type)
    // Centre of the clock's line in the open card, under the header line.
    val openY = NOW_TOP + type.header.lineHeight.value + slot.first + slot.second / 2f
    val chipScale = type.chip.fontSize.value / type.clock.fontSize.value
    val inkHalf = type.clock.fontSize.value * 0.34f
    Text(
        model.clock,
        Modifier
            .layout { measurable, constraints ->
                val placeable = measurable.measure(Constraints())
                layout(constraints.maxWidth, constraints.maxHeight) {
                    val p = position.value
                    val t = clockTravel(p)
                    val frame = cardFrame(0, p)
                    // Until it sets off, the clock shrinks with the open face it belongs to.
                    val face = frame.width / NOW_FOCUS.width
                    // Optical inset: the stem of the first figure sits over the stem of the title.
                    val openX = (16.dp.toPx() + placeable.width / 2f) * face
                    val x = openX + (frame.width.dp.toPx() / 2f - openX) * t
                    val y = openY * face + (frame.height / 2f - openY * face) * t
                    val size = face + (chipScale - face) * t
                    placeable.placeWithLayer((x - placeable.width / 2f).roundToInt(), (y.dp.toPx() - placeable.height / 2f).roundToInt()) {
                        scaleX = size
                        scaleY = size
                        alpha = edgeAlpha(frame.top + y - inkHalf * size, frame.top + y + inkHalf * size, EDGE_TOP_CLOCK)
                    }
                }
            }
            .lineBox(type.clock),
        style = type.clock, color = TarjetasColors.Clock, maxLines = 1, softWrap = false,
    )
}

// --- weather ----------------------------------------------------------------------------------

@Composable
internal fun BoxScope.WeatherCard(model: WeatherModel, role: Role, type: TarjetasType, labels: Labels) {
    val ringScale = type.fontScale
    when (role) {
        Role.HOME -> Row(
            Modifier.fillMaxSize().padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (model.degrees == null) {
                GlyphIcon(Glyph.OFFLINE, TarjetasColors.Muted, Modifier.size(GlyphSize))
                // Like the sky below, it narrows a size before the sun time cuts it.
                BoxWithConstraints(Modifier.padding(start = 10.dp).weight(1f)) {
                    val style = rememberWidestFit(labels.noWeather, maxWidth, type.conditionSizes)
                    Text(
                        labels.noWeather, Modifier.lineBox(style),
                        style = style, color = TarjetasColors.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            } else {
                model.glyph?.let { GlyphIcon(it, TarjetasColors.Amber, Modifier.padding(end = 9.dp).size(GlyphSize)) }
                Degrees(model.degrees, type.weatherRow, TarjetasColors.Text, ring = (5.5f * ringScale).dp, stroke = 1.4.dp)
                // The sky gives way before the sun time does: narrower, a size down, a shorter
                // word when it has one, and only then an ellipsis. Never under 18 px.
                BoxWithConstraints(Modifier.padding(start = 7.dp).weight(1f)) {
                    val options = remember(model.condition, model.conditionShort) { listOfNotNull(model.condition.orEmpty(), model.conditionShort) }
                    val (sky, style) = rememberFittedWording(options, maxWidth, type.conditionSizes)
                    Text(
                        sky, Modifier.lineBox(style),
                        style = style, color = TarjetasColors.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            model.sun?.let {
                SunMark(it.mark, it.rising, type.note, if (it.night) TarjetasColors.Soft else TarjetasColors.Amber, Modifier.padding(start = 6.dp))
            }
        }
        Role.OPEN -> Column(Modifier.fillMaxSize().padding(start = 18.dp, end = 18.dp, top = 13.dp)) {
            HeaderLine(stringResource(R.string.style_tarjetas_weather_title), type)
            if (model.degrees == null && model.sun == null) {
                EmptyBlock(labels.noWeather, labels.retry, TarjetasColors.Amber, type, Glyph.OFFLINE)
                return@Column
            }
            Row(
                Modifier.padding(top = if (type.large) 3.dp else 6.dp).height(type.degrees.lineHeight.value.dp).fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (model.degrees != null) {
                    Degrees(model.degrees, type.degrees, TarjetasColors.Text, ring = (10f * ringScale).dp, stroke = 2.dp)
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        model.condition?.let {
                            val title = remember(it) { it.replaceFirstChar { c -> c.titlecase(Locale.ROOT) } }
                            Text(title, Modifier.lineBox(type.title), style = type.title, color = TarjetasColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        if (model.detail.isNotEmpty()) FittingLine(model.detail, type.noteSizes, TarjetasColors.Muted)
                    }
                } else {
                    GlyphIcon(Glyph.OFFLINE, TarjetasColors.Muted, Modifier.size(28.dp))
                    Column(Modifier.padding(start = 12.dp).weight(1f)) {
                        Text(labels.noWeather, Modifier.lineBox(type.title), style = type.title, color = TarjetasColors.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        FittingLine(listOf(labels.retry), type.noteSizes, TarjetasColors.Amber)
                    }
                }
            }
            model.sun?.let { sun ->
                // By night the line is the night, from sunset to sunrise, and the dot is the moon's.
                val color = if (sun.night) TarjetasColors.Soft else TarjetasColors.Amber
                SunLine(sun.progress, color, tick = if (sun.night) TarjetasColors.Amber else TarjetasColors.Warn, modifier = Modifier.padding(top = if (type.large) 4.dp else 10.dp))
                BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 1.dp)) {
                    // Both ends take one size, the larger when the whole line fits ("ocaso 17:48 · en 1 h 08 min").
                    val style = rememberWidestFit(sun.label + sun.inTexts.first(), maxWidth - SUN_ROW_GAP.dp, type.noteSizes)
                    Row(Modifier.fillMaxWidth()) {
                        Text(sun.label, Modifier.lineBox(style), style = style, color = color, maxLines = 1, softWrap = false)
                        FittingLine(sun.inTexts, style, TarjetasColors.Muted, Modifier.weight(1f).padding(start = 8.dp), TextAlign.End)
                    }
                }
            }
            val hours = if (type.large) model.hours.take(3) else model.hours
            if (hours.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(top = if (type.large) 5.dp else 10.dp), horizontalArrangement = if (hours.size > 1) Arrangement.SpaceBetween else Arrangement.Start) {
                    hours.forEach { Text(it, Modifier.lineBox(type.note), style = type.note, color = TarjetasColors.Soft, maxLines = 1, softWrap = false) }
                }
            }
        }
        else -> Unit
    }
}

/** Between the two ends of the sun row: the 8 px of padding and a few of air, so the larger size is not taken by a hair. */
private const val SUN_ROW_GAP = 14

// --- body -------------------------------------------------------------------------------------

/** The first of [styles] in which [notes] fit in [width] beside [figure]; the last when none does. */
@Composable
private fun rememberNoteStyle(figure: String, figureStyle: TextStyle, notes: String, width: Dp, styles: List<TextStyle>): TextStyle {
    val measurer = rememberTextMeasurer(cacheSize = 0)
    val density = LocalDensity.current
    return remember(figure, figureStyle, notes, width, styles, density) {
        fun wide(text: String, style: TextStyle): Int = measurer.measure(text, style, softWrap = false, maxLines = 1).size.width
        val room = with(density) { width.roundToPx() } - wide(figure, figureStyle)
        styles.firstOrNull { wide(notes, it) <= room } ?: styles.last()
    }
}

@Composable
internal fun BoxScope.BodyCard(model: BodyModel, role: Role, type: TarjetasType, labels: Labels) {
    when (role) {
        // On the home the battery is already in the first card: this line is the steps alone.
        Role.HOME -> PeekLine(model.homeLine, type, if (model.stepsNumber != null) TarjetasColors.Steps else TarjetasColors.Muted)
        // A battery about to die is never dimmed.
        Role.PEEK -> PeekLine(model.summary, type, if (model.low) TarjetasColors.Warn else TarjetasColors.Peek)
        Role.OPEN -> Column(Modifier.fillMaxSize().padding(start = 18.dp, end = 18.dp, top = 13.dp)) {
            HeaderLine(stringResource(R.string.style_tarjetas_body_title), type)
            if (model.empty) {
                EmptyBlock(labels.noBody, model.stepsNote, if (model.needsPermission) TarjetasColors.Amber else TarjetasColors.Muted, type)
                return@Column
            }
            val air = !type.large
            // Both quantities are built the same way: figure, unit, a note at the far end, a bar.
            Row(Modifier.fillMaxWidth().padding(top = if (air) 4.dp else 1.dp)) {
                val tone = if (model.low) TarjetasColors.Warn else TarjetasColors.Text
                if (model.batteryNumber != null) {
                    FigureWithUnit(model.batteryNumber, "%", type.battery, type.percent, tone, Modifier.alignByBaseline())
                    FittingLine(
                        listOf(model.batteryNote), type.noteRoomySizes, if (model.low) TarjetasColors.Warn else TarjetasColors.Muted,
                        Modifier.weight(1f).padding(start = 8.dp).alignByBaseline(), TextAlign.End,
                    )
                } else {
                    Box(Modifier.height(with(LocalDensity.current) { type.battery.lineHeight.toDp() }), contentAlignment = Alignment.CenterStart) {
                        Text(model.batteryNote, Modifier.lineBox(type.title), style = type.title, color = TarjetasColors.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Bar(model.batteryLevel, if (model.low) TarjetasColors.Warn else TarjetasColors.Amber, Modifier.padding(top = if (air) 8.dp else 4.dp))
            if (model.stepsNumber != null) {
                BoxWithConstraints(Modifier.fillMaxWidth().padding(top = if (air) 16.dp else 8.dp)) {
                    // The unit and the goal take one size, the larger when both fit beside the figure.
                    val note = rememberNoteStyle(model.stepsNumber, type.steps, model.stepsUnit + model.stepsGoal, maxWidth - 15.dp, type.noteSizes)
                    Row(Modifier.fillMaxWidth()) {
                        Text(model.stepsNumber, Modifier.alignByBaseline().lineBox(type.steps), style = type.steps, color = TarjetasColors.Text, maxLines = 1, softWrap = false)
                        Text(model.stepsUnit, Modifier.padding(start = 7.dp).alignByBaseline().lineBox(note), style = note, color = TarjetasColors.Muted, maxLines = 1, softWrap = false)
                        Text(
                            model.stepsGoal, Modifier.weight(1f).padding(start = 8.dp).alignByBaseline().lineBox(note), style = note,
                            color = TarjetasColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
                        )
                    }
                }
                Bar(model.stepsProgress, TarjetasColors.Amber, Modifier.padding(top = if (air) 8.dp else 4.dp))
            } else {
                // The empty state takes two short lines: side by side the call to action would be cut.
                Text(
                    labels.noSteps, Modifier.padding(top = if (air) 16.dp else 8.dp).lineBox(type.title),
                    style = type.title, color = TarjetasColors.Soft, maxLines = 1,
                )
                FittingLine(
                    listOf(model.stepsNote), type.noteSizes,
                    if (model.needsPermission) TarjetasColors.Amber else TarjetasColors.Muted, Modifier.padding(top = 2.dp),
                )
            }
        }
        else -> Unit
    }
}

// --- notices ----------------------------------------------------------------------------------

/** The colour of a state, for its dot and its headline. */
private fun Tone.color(): Color = when (this) {
    Tone.WARN -> TarjetasColors.Warn
    Tone.ACCENT -> TarjetasColors.Amber
    Tone.OK -> TarjetasColors.Ok
    // Grey, not white: white next to green, amber and red would read as one more state.
    Tone.PLAIN -> TarjetasColors.Muted
    Tone.MUTED -> TarjetasColors.Faint
}

/**
 * The colour of the value of a row: information is soft, the unknown recedes, but no further
 * than a grey that still reads (5.9:1 on the card); its hollow dot says the rest.
 */
private fun Tone.ink(): Color = when (this) {
    Tone.PLAIN -> TarjetasColors.Soft
    Tone.MUTED -> TarjetasColors.Muted
    else -> color()
}

/** Rows of the notices card are this far apart; with more than [NOTICE_ROWS] they close up. */
private const val NOTICE_PITCH = 26
private const val NOTICE_PITCH_TIGHT = 21
private const val NOTICE_ROWS = 4
/** Narrower than this (five characters and the ellipsis) a key is not worth showing. */
private const val NOTICE_KEY_MIN = 52

@Composable
internal fun BoxScope.NoticesCard(model: NoticesModel, role: Role, type: TarjetasType) {
    when (role) {
        Role.PEEK -> PeekLine(
            model.summary, type,
            if (model.urgent) TarjetasColors.Warn else if (model.warnings > 0) TarjetasColors.Amber else TarjetasColors.Peek,
        )
        Role.OPEN -> Column(Modifier.fillMaxSize().padding(start = 18.dp, end = 18.dp, top = 13.dp)) {
            HeaderLine(stringResource(R.string.style_tarjetas_notices_title), type)
            // The one thing to know first, in words; everything else is a list under it.
            val headline = rememberFitted(model.headline, 240.dp, type.titleSizes)
            Text(
                headline.text, Modifier.padding(top = 3.dp).lineBox(type.title), style = headline.style, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (model.headlineTone == Tone.MUTED) TarjetasColors.Soft else if (model.headlineTone == Tone.PLAIN) TarjetasColors.Text else model.headlineTone.color(),
            )
            Spacer(Modifier.height(4.dp))
            val tight = model.rows.size > NOTICE_ROWS
            val pitch = if (tight) NOTICE_PITCH_TIGHT else NOTICE_PITCH
            val rowStyle = if (tight) type.rowTight else type.row
            model.rows.forEach { row ->
                Row(Modifier.fillMaxWidth().height(pitch.dp), verticalAlignment = Alignment.CenterVertically) {
                    StateDot(row.tone.color(), hollow = row.tone == Tone.MUTED)
                    // The key gives way first, and goes altogether rather than show two letters:
                    // the value is the variable part. A value with a tail ("22 min") is shortened
                    // before its tail is.
                    Text(
                        row.key,
                        Modifier.padding(start = 8.dp).weight(1f).layout { measurable, constraints ->
                            val shown = constraints.maxWidth >= (NOTICE_KEY_MIN * type.fontScale).dp.roundToPx()
                            val placeable = measurable.measure(constraints)
                            layout(placeable.width, placeable.height) { if (shown) placeable.place(0, 0) }
                        }.lineBox(rowStyle),
                        style = rowStyle, color = TarjetasColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    Row(Modifier.padding(start = 6.dp)) {
                        // A value too long for the whole row narrows before it is cut.
                        var narrow by remember(row.value, rowStyle) { mutableStateOf(false) }
                        Text(
                            row.value, Modifier.weight(1f, fill = false).lineBox(rowStyle),
                            style = if (narrow) type.narrow(rowStyle) else rowStyle,
                            color = row.tone.ink(), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                            onTextLayout = { if (it.hasVisualOverflow) narrow = true },
                        )
                        row.tail?.let {
                            Text(" · $it", Modifier.lineBox(rowStyle), style = rowStyle, color = TarjetasColors.Muted, maxLines = 1, softWrap = false)
                        }
                    }
                }
            }
        }
        else -> Unit
    }
}

// --- always-on --------------------------------------------------------------------------------

/**
 * The always-on screen: the time, the next event and one line of date and battery, in three
 * greys on black. No cards, no lines, no prompts, whatever was open when the screen dimmed; the
 * whole block moves a few pixels every minute so nothing burns in. The only colour is a dot
 * when the event is about to start.
 */
@Composable
internal fun AmbientFace(model: AmbientModel, minuteOfDay: Int, type: TarjetasType) {
    val shift = ambientShift(minuteOfDay)
    val clockLine = type.ambientClock.lineHeight.value
    Column(
        // The clock is centred on y = 150 whatever the type size; the two lines hang under it.
        Modifier.fillMaxSize().offset(x = shift.first.dp, y = shift.second.dp).padding(top = (AMBIENT_CLOCK_Y - clockLine / 2f).dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(
            model.clock, Modifier.lineBox(type.ambientClock),
            style = type.ambientClock, color = TarjetasColors.AmbientClock, maxLines = 1, softWrap = false,
        )
        model.event?.let { event ->
            val line = rememberFitted(event, if (model.soon) 264.dp else 280.dp, type.ambientEventSizes)
            Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (model.soon) Spacer(Modifier.padding(end = 8.dp).size(6.dp).drawBehind { drawCircle(TarjetasColors.Amber) })
                Text(line.text, Modifier.lineBox(type.ambientEvent), style = line.style, color = TarjetasColors.AmbientEvent, maxLines = 1, softWrap = false)
            }
        }
        Text(model.footer, Modifier.padding(top = 13.dp).lineBox(type.labelLarge), style = type.labelLarge, color = TarjetasColors.AmbientFoot, maxLines = 1, softWrap = false)
    }
}

private const val AMBIENT_CLOCK_Y = 150f

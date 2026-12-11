package dev.caio.watchlauncher.style.tarjetas

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.Text
import java.util.Locale

/**
 * One card of the pile. Its box, opacity, corner and border follow [cardFrame] for the animated
 * [position]; those are read in the layout and draw phases only, so a card change recomposes
 * nothing but the cards whose [Role] flips.
 */
@Composable
internal fun StackCard(
    card: Int,
    position: State<Float>,
    ambient: Boolean,
    onClick: () -> Unit,
    content: @Composable BoxScope.(Role) -> Unit,
) {
    val role by remember(card) { derivedStateOf { roleOf(card, position.value) } }
    val interaction = remember { MutableInteractionSource() }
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
            .graphicsLayer { alpha = cardFrame(card, position.value).alpha }
            .drawWithCache {
                val fill = Brush.verticalGradient(listOf(TarjetasColors.CardTop, TarjetasColors.CardBottom), 0f, size.height)
                val hair = 1.dp.toPx()
                val border = Stroke(hair)
                val halo = Stroke(4.dp.toPx())
                onDrawBehind {
                    val frame = cardFrame(card, position.value)
                    val radius = frame.corner.dp.toPx()
                    if (!ambient) {
                        if (frame.focus > 0f) {
                            // The soft warm glow of the focused card: three fading rings, drawn once per frame.
                            for (ring in 1..3) {
                                val out = ring * halo.width - halo.width / 2f
                                drawRoundRect(
                                    color = TarjetasColors.Glow,
                                    topLeft = Offset(-out, -out),
                                    size = Size(size.width + 2 * out, size.height + 2 * out),
                                    cornerRadius = CornerRadius(radius + out),
                                    style = halo,
                                    alpha = 0.07f * frame.focus * (4 - ring) / 3f,
                                )
                            }
                            drawRoundRect(
                                color = TarjetasColors.FocusRing,
                                topLeft = Offset(-hair, -hair),
                                size = Size(size.width + 2 * hair, size.height + 2 * hair),
                                cornerRadius = CornerRadius(radius + hair),
                                style = border,
                                alpha = frame.focus,
                            )
                        }
                        drawRoundRect(fill, cornerRadius = CornerRadius(radius))
                    }
                    drawRoundRect(
                        color = lerp(TarjetasColors.CardBorder, TarjetasColors.FocusBorder, frame.focus),
                        topLeft = Offset(hair / 2f, hair / 2f),
                        size = Size(size.width - hair, size.height - hair),
                        cornerRadius = CornerRadius(radius),
                        style = border,
                    )
                }
            }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .clipToBounds(),
        content = { content(role) },
    )
}

// --- shared pieces ----------------------------------------------------------------------------

/** "● AHORA ........ vie 11 dic": the first line of every open card. */
@Composable
private fun HeaderLine(label: String, trailing: String, type: TarjetasType) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Spacer(Modifier.size(7.dp).drawBehind { drawCircle(TarjetasColors.Amber) })
        Text(
            label, Modifier.padding(start = 7.dp).weight(1f),
            style = type.mono, color = TarjetasColors.Amber, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
        Text(trailing, Modifier.padding(start = 8.dp), style = type.mono, color = TarjetasColors.Muted, maxLines = 1)
    }
}

/** The one mono line of a card peeking below the focus. */
@Composable
internal fun BoxScope.PeekLine(text: String, type: TarjetasType, color: Color = TarjetasColors.Text) {
    Text(
        text, Modifier.align(Alignment.TopCenter).padding(start = 14.dp, end = 14.dp, top = 10.dp),
        style = type.mono, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
    )
}

/** The one italic line of a card folded away above the focus; it sits low because the top is off the round screen. */
@Composable
private fun BoxScope.GoneLine(text: String, type: TarjetasType) {
    Text(
        text, Modifier.align(Alignment.TopCenter).padding(start = 12.dp, end = 12.dp, top = 22.dp),
        style = type.gone, color = TarjetasColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
    )
}

@Composable
private fun position(card: Int): String = stringResource(R.string.style_tarjetas_position, card + 1, CARD_COUNT)

/**
 * A thin horizontal gauge, as the daylight line of the mock-up: a hairline track, an amber part
 * up to [progress] with a dot on its end, and optionally the vermilion end tick (sunset).
 * [progress] null draws the bare track: the honest "unknown".
 */
@Composable
private fun Gauge(progress: Float?, endTick: Boolean, color: Color, modifier: Modifier = Modifier) {
    Spacer(
        modifier.fillMaxWidth().height(18.dp).drawWithCache {
            val hair = 1.dp.toPx()
            val line = 1.5.dp.toPx()
            val ring = Stroke(hair)
            val pad = 2.dp.toPx()
            val y = size.height / 2f
            val end = size.width - pad
            onDrawBehind {
                drawLine(TarjetasColors.BarTrack, Offset(pad, y), Offset(end, y), hair)
                if (endTick) drawLine(TarjetasColors.Warn, Offset(end, y - 5.dp.toPx()), Offset(end, y + 5.dp.toPx()), line)
                if (progress != null) {
                    val x = pad + (end - pad) * progress.coerceIn(0f, 1f)
                    drawLine(color, Offset(pad, y), Offset(x, y), line)
                    drawCircle(color, 5.dp.toPx(), Offset(x, y))
                    drawCircle(color, 8.dp.toPx(), Offset(x, y), alpha = 0.35f, style = ring)
                }
            }
        },
    )
}

// --- now --------------------------------------------------------------------------------------

@Composable
internal fun BoxScope.NowCard(model: NowModel, role: Role, type: TarjetasType) {
    when (role) {
        Role.GONE -> GoneLine(model.summary, type)
        Role.RICH, Role.UNDER -> PeekLine(model.summary, type)
        Role.FOCUS -> Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 13.dp)) {
            HeaderLine(stringResource(R.string.style_tarjetas_now_title), model.date, type)
            Text(model.clock, Modifier.padding(top = 2.dp), style = type.clock, color = TarjetasColors.Text, maxLines = 1, softWrap = false)
            Text(
                model.title, style = type.event, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (model.hasEvent) TarjetasColors.Text else TarjetasColors.Soft,
            )
            Text(
                model.detail, Modifier.padding(top = 3.dp), style = type.mono, maxLines = 1, overflow = TextOverflow.Ellipsis,
                color = if (model.action == NowAction.NONE) TarjetasColors.Muted else TarjetasColors.Amber,
            )
        }
    }
}

// --- weather ----------------------------------------------------------------------------------

@Composable
internal fun BoxScope.WeatherCard(model: WeatherModel, role: Role, type: TarjetasType, labels: Labels) {
    when (role) {
        Role.GONE -> GoneLine(model.summary, type)
        Role.UNDER -> PeekLine(model.summary, type)
        Role.RICH -> Row(
            Modifier.fillMaxSize().padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            model.glyph?.let { GlyphIcon(it, TarjetasColors.Amber, Modifier.size(GlyphSize)) }
            val line = remember(model.temperature, model.condition, labels) {
                buildAnnotatedString {
                    val small = SpanStyle(fontStyle = FontStyle.Italic, fontSize = 19.sp, color = TarjetasColors.Soft)
                    if (model.temperature == null) {
                        withStyle(small) { append(labels.noWeather) }
                    } else {
                        append(model.temperature)
                        model.condition?.let { withStyle(small) { append(" $it") } }
                    }
                }
            }
            Text(line, Modifier.weight(1f), style = type.weatherRow, color = TarjetasColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            model.sunMark?.let { Text(it, style = type.mono, color = TarjetasColors.Amber, maxLines = 1) }
        }
        Role.FOCUS -> Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 13.dp)) {
            HeaderLine(stringResource(R.string.style_tarjetas_weather_title), position(1), type)
            Row(
                Modifier.padding(top = 4.dp).heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                if (model.temperature != null) {
                    Text(model.temperature, style = type.degrees, color = TarjetasColors.Text, maxLines = 1, softWrap = false)
                    Column {
                        model.condition?.let {
                            val title = remember(it) { it.replaceFirstChar { c -> c.titlecase(Locale.ROOT) } }
                            Text(title, style = type.eventSmall, color = TarjetasColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        model.minWind?.let {
                            Text(it, style = type.mono, color = TarjetasColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                } else {
                    Column {
                        Text(labels.noWeather, style = type.eventSmall, color = TarjetasColors.Soft, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            stringResource(R.string.style_tarjetas_no_weather_detail),
                            style = type.mono, color = TarjetasColors.Amber, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            Gauge(model.dayProgress, endTick = model.sunLabel != null, color = TarjetasColors.Amber, modifier = Modifier.padding(top = 6.dp))
            if (model.sunLabel != null) {
                Row(Modifier.fillMaxWidth()) {
                    Text(model.sunLabel, style = type.mono, color = TarjetasColors.Amber, maxLines = 1)
                    Text(
                        model.lightLeft.orEmpty(), Modifier.weight(1f).padding(start = 8.dp),
                        style = type.mono, color = TarjetasColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
                    )
                }
            } else {
                Text(stringResource(R.string.style_tarjetas_no_sun), style = type.mono, color = TarjetasColors.Muted, maxLines = 1)
            }
            if (model.hours.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().padding(top = 7.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    model.hours.forEach { Text(it, style = type.mono, color = TarjetasColors.Soft, maxLines = 1, softWrap = false) }
                }
            }
        }
    }
}

// --- body -------------------------------------------------------------------------------------

@Composable
internal fun BoxScope.BodyCard(model: BodyModel, role: Role, type: TarjetasType) {
    when (role) {
        Role.GONE -> GoneLine(model.summary, type)
        Role.RICH, Role.UNDER -> PeekLine(model.summary, type)
        Role.FOCUS -> Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 13.dp)) {
            HeaderLine(stringResource(R.string.style_tarjetas_body_title), position(2), type)
            Row(
                Modifier.padding(top = 4.dp).heightIn(min = 56.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                model.batteryText?.let {
                    Text(
                        it, style = type.degrees, maxLines = 1, softWrap = false,
                        color = if (model.low) TarjetasColors.Warn else TarjetasColors.Text,
                    )
                }
                Column {
                    Text(
                        model.batteryCaption, style = type.eventSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = if (model.batteryText == null) TarjetasColors.Soft else TarjetasColors.Text,
                    )
                    model.batteryNote?.let {
                        Text(it, style = type.mono, color = TarjetasColors.Warn, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            Gauge(
                model.batteryLevel, endTick = false,
                color = if (model.low) TarjetasColors.Warn else TarjetasColors.Amber,
                modifier = Modifier.padding(top = 6.dp),
            )
            Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    model.stepsText ?: stringResource(R.string.style_tarjetas_no_steps),
                    style = type.event, maxLines = 1, softWrap = false,
                    color = if (model.stepsText == null) TarjetasColors.Soft else TarjetasColors.Text,
                )
                Text(
                    when {
                        model.stepsText != null -> stringResource(R.string.style_tarjetas_steps_today)
                        model.needsPermission -> stringResource(R.string.style_tarjetas_grant)
                        else -> stringResource(R.string.style_tarjetas_no_steps_sensor)
                    },
                    Modifier.weight(1f).padding(start = 8.dp),
                    style = type.mono, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
                    color = if (model.stepsText == null && model.needsPermission) TarjetasColors.Amber else TarjetasColors.Muted,
                )
            }
        }
    }
}

// --- notices ----------------------------------------------------------------------------------

private fun Tone.color(): Color = when (this) {
    Tone.WARN -> TarjetasColors.Warn
    Tone.ACCENT -> TarjetasColors.Amber
    Tone.OK -> TarjetasColors.Ok
    Tone.PLAIN -> TarjetasColors.Text
    Tone.MUTED -> TarjetasColors.Muted
}

@Composable
internal fun BoxScope.NoticesCard(model: NoticesModel, role: Role, type: TarjetasType) {
    val summaryColor = if (model.warnings > 0) TarjetasColors.Amber else TarjetasColors.Text
    when (role) {
        Role.GONE -> GoneLine(model.summary, type)
        Role.RICH, Role.UNDER -> PeekLine(model.summary, type, summaryColor)
        Role.FOCUS -> Column(Modifier.fillMaxSize().padding(horizontal = 20.dp, vertical = 13.dp)) {
            HeaderLine(stringResource(R.string.style_tarjetas_notices_title), position(3), type)
            Spacer(Modifier.height(6.dp))
            model.rows.forEach { row ->
                val tone = row.tone.color()
                Row(Modifier.fillMaxWidth().heightIn(min = 22.dp), verticalAlignment = Alignment.CenterVertically) {
                    Spacer(
                        Modifier.width(12.dp).height(5.dp).drawWithCache {
                            val hollow = Stroke(1.dp.toPx())
                            val centre = Offset(2.5.dp.toPx(), size.height / 2f)
                            onDrawBehind {
                                // Unknown rows get a hollow dot: there is no state to colour.
                                if (row.tone == Tone.MUTED) {
                                    drawCircle(tone, 2.dp.toPx(), centre, style = hollow)
                                } else {
                                    drawCircle(tone, 2.5.dp.toPx(), centre)
                                }
                            }
                        },
                    )
                    Text(row.key, style = type.mono, color = TarjetasColors.Muted, maxLines = 1, softWrap = false)
                    Text(
                        row.value, Modifier.weight(1f).padding(start = 8.dp),
                        style = type.mono, color = tone, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End,
                    )
                }
            }
        }
    }
}

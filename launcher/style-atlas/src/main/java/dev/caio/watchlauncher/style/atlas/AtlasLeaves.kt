package dev.caio.watchlauncher.style.atlas

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Text
import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.ClaudeSession
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.rememberAppIcon

// The five leaves of the atlas. Each takes values already derived from LauncherState (see
// AtlasLogic.kt), so a leaf recomposes only when what it shows changes.

// ---------------------------------------------------------------- Hoy

@Composable
internal fun HoyLeaf(
    date: String,
    time: String,
    next: NextUp,
    canAskCalendar: Boolean,
    stats: HoyStats,
    ambient: Boolean,
    type: AtlasType,
    m: AtlasMetrics,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = m.d(14f))) {
        FitHeight(Modifier.weight(AtlasGeometry.HOY_SPLIT).fillMaxWidth(), verticalBias = 1f) {
            Column(Modifier.fillMaxWidth().padding(top = m.d(10f), bottom = m.d(11f)), horizontalAlignment = Alignment.CenterHorizontally) {
                FitWidth { Text(date, style = type.heading, color = if (ambient) AtlasColors.AmbientDate else LauncherColors.Amber, maxLines = 1, softWrap = false) }
                FitWidth {
                    Text(
                        time,
                        style = type.time,
                        color = if (ambient) AtlasColors.AmbientTime else LauncherColors.Chalk,
                        fontWeight = if (ambient) FontWeight.ExtraLight else FontWeight.Light,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                Spacer(Modifier.height(m.d(6f)))
                NextLines(next, canAskCalendar, ambient, type)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).alpha(if (ambient) 0.55f else 1f).background(AtlasColors.Hair))
        Box(
            Modifier.weight(1f - AtlasGeometry.HOY_SPLIT).fillMaxWidth().alpha(if (ambient) 0.55f else 1f),
            contentAlignment = Alignment.TopCenter,
        ) {
            FitWidth(Modifier.padding(top = m.d(10f))) {
                Row(horizontalArrangement = Arrangement.spacedBy(m.d(14f)), verticalAlignment = Alignment.CenterVertically) {
                    val missing = stringResource(R.string.style_atlas_missing)
                    val batteryColor = when (stats.batteryTone) {
                        BatteryTone.LOW -> LauncherColors.Vermilion
                        BatteryTone.CHARGING -> LauncherColors.Amber
                        BatteryTone.NORMAL -> LauncherColors.Chalk
                    }
                    Stat(stats.battery, missing, batteryColor, type, m) { color -> drawBattery(color, stats.batteryLevel) }
                    Stat(stats.steps, missing, LauncherColors.Chalk, type, m) { color -> drawPath(AtlasIcons.steps, color) }
                    Stat(stats.temperature, missing, LauncherColors.Chalk, type, m) { color ->
                        if (stats.night) drawPath(AtlasIcons.moon, color) else drawSun(color)
                    }
                }
            }
        }
    }
}

@Composable
private fun NextLines(next: NextUp, canAskCalendar: Boolean, ambient: Boolean, type: AtlasType) {
    when (next) {
        is NextUp.Event -> {
            val accent = if (ambient) AtlasColors.AmbientAccent else LauncherColors.Vermilion
            val line = remember(next, accent) {
                buildAnnotatedString {
                    withStyle(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)) { append(next.time) }
                    append(' ')
                    append(next.title)
                }
            }
            // The title may be long: it takes the ellipsis, and the countdown keeps its own line.
            Text(line, style = type.next, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            Text(next.until, style = type.next, color = LauncherColors.ChalkDim, maxLines = 1, textAlign = TextAlign.Center)
        }
        NextUp.Free -> Text(stringResource(R.string.style_atlas_free), style = type.next, color = LauncherColors.ChalkDim, textAlign = TextAlign.Center)
        NextUp.NoCalendar -> {
            Text(stringResource(R.string.style_atlas_no_calendar), style = type.next, color = LauncherColors.ChalkDim, textAlign = TextAlign.Center)
            if (canAskCalendar) {
                Text(stringResource(R.string.style_atlas_grant), style = type.sub, color = LauncherColors.Amber, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun Stat(text: String?, missing: String, color: Color, type: AtlasType, m: AtlasMetrics, icon: DrawScope.(Color) -> Unit) {
    val tint = if (text == null) LauncherColors.ChalkDim else color
    Row(verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(m.d(15f, 9.dp))) { scale(size.width / 16f, pivot = Offset.Zero) { icon(tint) } }
        Spacer(Modifier.width(m.d(5f)))
        Text(text ?: missing, style = type.stat, color = tint, maxLines = 1, softWrap = false)
    }
}

/** The mock-up's 16-unit icons. Shapes are built once; drawing them allocates nothing. */
private object AtlasIcons {
    val steps: Path = PathParser().parsePathString(
        "M5 2c1.6 0 2.2 2.2 1.8 4.4-.3 1.6-1.3 2.6-2.4 2.4S3 7.2 3.2 5.4C3.4 3.6 4 2 5 2z" +
            "M4.1 10.4l2.6.4-.3 2.1c-.2 1-1 1.5-1.8 1.3-.8-.2-1.1-1-.9-1.8z" +
            "M11 5c1 0 1.6 1.6 1.8 3.4.2 1.8-.4 3.2-1.5 3.4s-2.1-.8-2.4-2.4C8.5 7.2 9.4 5 11 5z",
    ).toPath()
    val moon: Path = PathParser().parsePathString("M12.6 9.8A5.3 5.3 0 0 1 6.2 3.4 5.3 5.3 0 1 0 12.6 9.8z").toPath()
    val outline = Stroke(1.5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val bodyRadius = CornerRadius(2f)
    val fillRadius = CornerRadius(1f)
    val capRadius = CornerRadius(0.5f)
}

private fun DrawScope.drawBattery(color: Color, level: Int?) {
    drawRoundRect(color, Offset(2f, 4f), Size(11f, 8f), AtlasIcons.bodyRadius, style = AtlasIcons.outline)
    drawRoundRect(color, Offset(13.5f, 6.5f), Size(1.5f, 3f), AtlasIcons.capRadius)
    if (level != null && level > 0) {
        // The charge bar grows with the real level; an unknown battery stays an empty outline.
        drawRoundRect(color, Offset(3.5f, 5.5f), Size(8f * level.coerceAtMost(100) / 100f, 5f), AtlasIcons.fillRadius)
    }
}

private fun DrawScope.drawSun(color: Color) {
    drawCircle(color, 2.8f, Offset(8f, 8f))
    for (i in 0 until 8) {
        val a = i * Math.PI / 4
        val cos = kotlin.math.cos(a).toFloat()
        val sin = kotlin.math.sin(a).toFloat()
        drawLine(color, Offset(8f + 4.6f * cos, 8f + 4.6f * sin), Offset(8f + 6.4f * cos, 8f + 6.4f * sin), 1.3f, StrokeCap.Round)
    }
}

// ---------------------------------------------------------------- shared pieces

@Composable
private fun Heading(text: String, type: AtlasType, m: AtlasMetrics) {
    Text(text, style = type.heading, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(bottom = m.d(6f)))
}

@Composable
private fun Hairline() {
    Box(Modifier.fillMaxWidth().height(1.dp).background(AtlasColors.Hair))
}

/** A leaf whose content may be taller than the leaf: it scrolls by touch inside the leaf's outline. */
@Composable
private fun ScrollLeaf(m: AtlasMetrics, content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .clip(RoundedCornerShape(m.d(AtlasGeometry.LEAF_CORNER)))
            .verticalScroll(rememberScrollState())
            .padding(start = m.d(18f), end = m.d(12f), top = m.d(14f), bottom = m.d(14f)),
    ) { content() }
}

/** An empty state: a quiet sentence, plus the way out when a permission is what is missing. */
@Composable
private fun EmptyNote(text: String, type: AtlasType, m: AtlasMetrics, onGrant: (() -> Unit)? = null) {
    val base = Modifier.fillMaxWidth()
    Column(
        if (onGrant != null) base.heightIn(min = m.touch).clickable(onClick = onGrant) else base,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(text, style = type.empty)
        if (onGrant != null) Text(stringResource(R.string.style_atlas_grant), style = type.sub, color = LauncherColors.Amber)
    }
}

// ---------------------------------------------------------------- Agenda

@Composable
internal fun AgendaLeaf(rows: List<AgendaRow>?, onGrant: (() -> Unit)?, type: AtlasType, m: AtlasMetrics) {
    ScrollLeaf(m) {
        Heading(stringResource(R.string.style_atlas_agenda_title), type, m)
        when {
            rows == null && onGrant != null -> EmptyNote(stringResource(R.string.style_atlas_agenda_no_access), type, m, onGrant)
            rows == null -> EmptyNote(stringResource(R.string.style_atlas_agenda_no_provider), type, m)
            rows.isEmpty() -> EmptyNote(stringResource(R.string.style_atlas_agenda_free), type, m)
            else -> rows.forEachIndexed { index, row ->
                if (index > 0) Hairline()
                AgendaRowView(row, type, m)
            }
        }
    }
}

@Composable
private fun AgendaRowView(row: AgendaRow, type: AtlasType, m: AtlasMetrics) {
    Row(Modifier.fillMaxWidth().padding(vertical = m.d(7f)), verticalAlignment = Alignment.CenterVertically) {
        val starColor = if (row.next) LauncherColors.Vermilion else LauncherColors.Chalk
        Canvas(Modifier.size(m.d(18f, 10.dp))) {
            scale(size.width / 18f, pivot = Offset.Zero) {
                if (row.magnitude == 0) drawCircle(starColor, 3.6f, Offset(9f, 9f), style = AtlasIcons.outline)
                else drawCircle(starColor, STAR_RADII[row.magnitude.coerceIn(1, 3)], Offset(9f, 9f))
            }
        }
        Spacer(Modifier.width(m.d(6f)))
        Column(Modifier.weight(1f)) {
            val allDay = stringResource(R.string.style_atlas_all_day)
            val sub = type.sub
            val head: AnnotatedString = remember(row, allDay, sub) {
                buildAnnotatedString {
                    if (row.time != null) append(row.time) else withStyle(sub.toSpanStyle()) { append(allDay) }
                    if (row.next && row.detail != null) {
                        withStyle(sub.toSpanStyle().copy(color = LauncherColors.Vermilion)) { append("  "); append(row.detail) }
                    }
                }
            }
            Text(head, style = type.row, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(row.title, style = type.rowLight, maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (!row.next && row.detail != null) {
                Text(row.detail, style = type.sub, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

private val STAR_RADII = floatArrayOf(0f, 2.4f, 4.2f, 6.4f)

// ---------------------------------------------------------------- Salud

/** The weather metric's words, resolved from resources by the caller. */
internal data class WeatherWords(val temperature: String, val detail: String?, val rain: String?)

@Composable
internal fun SaludLeaf(
    steps: StepsMetric?,
    onGrantSteps: (() -> Unit)?,
    light: LightMetric?,
    weather: WeatherWords?,
    type: AtlasType,
    m: AtlasMetrics,
) {
    ScrollLeaf(m) {
        Heading(stringResource(R.string.style_atlas_salud_title), type, m)
        Metric(stringResource(R.string.style_atlas_steps), type, m) {
            if (steps == null) {
                EmptyNote(stringResource(R.string.style_atlas_steps_empty), type, m, onGrantSteps)
            } else {
                ValueLine(steps.value, stringResource(R.string.style_atlas_steps_today), type, m)
                Ruler(steps.fraction, m)
            }
        }
        Hairline()
        Metric(stringResource(R.string.style_atlas_light), type, m) {
            when (light) {
                null -> EmptyNote(stringResource(R.string.style_atlas_light_empty), type, m)
                is LightMetric.Day -> ValueLine(light.left, stringResource(R.string.style_atlas_light_day, light.sunset), type, m)
                is LightMetric.BeforeSunrise -> ValueLine(light.until, stringResource(R.string.style_atlas_light_dawn, light.sunrise), type, m)
                is LightMetric.Night -> ValueLine(
                    stringResource(R.string.style_atlas_light_night),
                    stringResource(R.string.style_atlas_light_night_since, light.sunset), type, m,
                )
            }
        }
        Hairline()
        Metric(stringResource(R.string.style_atlas_weather), type, m) {
            if (weather == null) {
                EmptyNote(stringResource(R.string.style_atlas_weather_empty), type, m)
            } else {
                ValueLine(weather.temperature, weather.detail, type, m)
                if (weather.rain != null) Text(weather.rain, style = type.sub, color = LauncherColors.Amber)
            }
        }
    }
}

@Composable
private fun Metric(key: String, type: AtlasType, m: AtlasMetrics, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = m.d(8f))) {
        Text(key, style = type.key, maxLines = 1)
        content()
    }
}

/** The figure and, when it fits beside it, its unit or note; otherwise the note drops below. */
@Composable
private fun ValueLine(value: String, small: String?, type: AtlasType, m: AtlasMetrics) {
    Text(value, style = type.value, maxLines = 1, overflow = TextOverflow.Ellipsis)
    if (small != null) Text(small, style = type.sub, maxLines = 2, overflow = TextOverflow.Ellipsis)
}

/** The mock-up's ruler: a hairline with quarter marks and a teal bar as long as the measure. */
@Composable
private fun Ruler(fraction: Float, m: AtlasMetrics) {
    Canvas(Modifier.fillMaxWidth().padding(top = m.d(4f)).height(m.d(10f, 6.dp))) {
        val unit = size.height / 10f
        val hair = AtlasColors.Hair
        drawRect(hair, Offset(0f, 4f * unit), Size(size.width, unit.coerceAtLeast(1f)))
        for (i in 1..4) {
            val x = (size.width - 1f) * i / 4f
            drawRect(hair, Offset(x, 0f), Size(unit.coerceAtLeast(1f), size.height))
        }
        drawRoundRect(LauncherColors.Teal, Offset(0f, 3f * unit), Size(size.width * fraction.coerceIn(0f, 1f), 3f * unit), CornerRadius(1.5f * unit))
    }
}

// ---------------------------------------------------------------- Apps

@Composable
internal fun AppsLeaf(
    apps: List<AppInfo>,
    frequent: Boolean,
    total: Int,
    onLaunch: (AppInfo) -> Unit,
    onAll: () -> Unit,
    onSwitcher: () -> Unit,
    type: AtlasType,
    m: AtlasMetrics,
) {
    ScrollLeaf(m) {
        Heading(stringResource(if (frequent) R.string.style_atlas_apps_frequent else R.string.style_atlas_apps_title), type, m)
        if (total == 0) EmptyNote(stringResource(R.string.style_atlas_apps_empty), type, m)
        apps.forEachIndexed { index, app ->
            if (index > 0) Hairline()
            AppRow(app, selected = false, type, m) { onLaunch(app) }
        }
        if (total > 0) {
            Hairline()
            ActionRow(stringResource(R.string.style_atlas_apps_all), total.toString(), AllEntry.Back, selected = false, type, m, onAll)
        }
        Hairline()
        ActionRow(stringResource(R.string.style_atlas_apps_switcher), null, AllEntry.Switcher, selected = false, type, m, onSwitcher)
    }
}

/**
 * "Todas las apps": every launchable app. The bezel moves [selected]; the list follows it.
 * Touch scrolls freely and a tap on any row acts on that row.
 */
@Composable
internal fun AllAppsLeaf(
    entries: List<AllEntry>,
    selected: Int,
    onLaunch: (AppInfo) -> Unit,
    onBack: () -> Unit,
    onSwitcher: () -> Unit,
    type: AtlasType,
    m: AtlasMetrics,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(selected) {
        // Keep one row of context above the selection.
        listState.animateScrollToItem((selected - 1).coerceAtLeast(0))
    }
    LazyColumn(
        Modifier.fillMaxSize().clip(RoundedCornerShape(m.d(AtlasGeometry.LEAF_CORNER))),
        state = listState,
        contentPadding = PaddingValues(start = m.d(14f), end = m.d(8f), top = m.d(10f), bottom = m.d(10f)),
    ) {
        itemsIndexed(entries, key = { _, entry -> entry.key }, contentType = { _, entry -> entry is AllEntry.App }) { index, entry ->
            when (entry) {
                is AllEntry.App -> AppRow(entry.app, index == selected, type, m) { onLaunch(entry.app) }
                AllEntry.Back -> ActionRow(stringResource(R.string.style_atlas_apps_back), null, entry, index == selected, type, m, onBack)
                AllEntry.Switcher -> ActionRow(stringResource(R.string.style_atlas_apps_switcher), null, entry, index == selected, type, m, onSwitcher)
            }
        }
    }
}

private fun Modifier.row(selected: Boolean, m: AtlasMetrics, onClick: () -> Unit): Modifier = this
    .fillMaxWidth()
    .heightIn(min = m.touch)
    .clip(RoundedCornerShape(m.d(10f)))
    .then(if (selected) Modifier.background(AtlasColors.Selected).drawBehind { drawSelectionBar() } else Modifier)
    .clickable(onClick = onClick)
    .padding(start = m.d(8f), end = m.d(6f))

private fun DrawScope.drawSelectionBar() {
    val w = 2.dp.toPx()
    drawRect(LauncherColors.Vermilion, Offset(0f, size.height * 0.2f), Size(w, size.height * 0.6f))
}

private fun iconSize(m: AtlasMetrics): Dp = m.d(26f, 22.dp)

@Composable
private fun AppRow(app: AppInfo, selected: Boolean, type: AtlasType, m: AtlasMetrics, onClick: () -> Unit) {
    Row(Modifier.row(selected, m, onClick), verticalAlignment = Alignment.CenterVertically) {
        val size = iconSize(m)
        val icon = rememberAppIcon(app, size)
        if (icon != null) {
            Image(icon, contentDescription = null, modifier = Modifier.size(size).clip(CircleShape))
        } else {
            // No icon (yet): the mock-up's ring with the app's initial, never a stand-in picture.
            Box(Modifier.size(size).drawBehind { drawRing(LauncherColors.ChalkDim) }, contentAlignment = Alignment.Center) {
                Text(appInitial(app.label), style = type.sub, color = LauncherColors.Chalk, maxLines = 1)
            }
        }
        Spacer(Modifier.width(m.d(10f)))
        Text(app.label, style = type.row, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun ActionRow(label: String, count: String?, kind: AllEntry, selected: Boolean, type: AtlasType, m: AtlasMetrics, onClick: () -> Unit) {
    Row(Modifier.row(selected, m, onClick), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(iconSize(m))) {
            val c = LauncherColors.ChalkDim
            val r = size.minDimension / 2f
            when (kind) {
                AllEntry.Switcher -> {
                    // Half-filled disc: "appearance".
                    drawRing(c)
                    drawArc(c, 90f, 180f, useCenter = true, topLeft = Offset(r * 0.3f, r * 0.3f), size = Size(r * 1.4f, r * 1.4f))
                }
                else -> {
                    // The mock-up's "+" in a faint disc for the full list; a chevron for the way back.
                    val arm = r * 0.42f
                    val w = 1.5.dp.toPx()
                    if (count != null) {
                        drawLine(c, Offset(r - arm, r), Offset(r + arm, r), w, StrokeCap.Round)
                        drawLine(c, Offset(r, r - arm), Offset(r, r + arm), w, StrokeCap.Round)
                    } else {
                        drawLine(c, Offset(r + arm * 0.5f, r - arm), Offset(r - arm * 0.5f, r), w, StrokeCap.Round)
                        drawLine(c, Offset(r - arm * 0.5f, r), Offset(r + arm * 0.5f, r + arm), w, StrokeCap.Round)
                    }
                }
            }
        }
        Spacer(Modifier.width(m.d(10f)))
        Text(label, style = type.row, color = LauncherColors.ChalkDim, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (count != null) Text(count, style = type.sub, maxLines = 1)
    }
}

private fun DrawScope.drawRing(color: Color) {
    val w = 1.5.dp.toPx()
    drawCircle(color, size.minDimension / 2f - w / 2f, style = Stroke(w))
}

// ---------------------------------------------------------------- Claude

@Composable
internal fun ClaudeLeaf(session: ClaudeSession?, tech: TechLines, type: AtlasType, m: AtlasMetrics) {
    FitHeight(Modifier.fillMaxSize().padding(start = m.d(18f), end = m.d(12f))) {
        Column(Modifier.fillMaxWidth().padding(vertical = m.d(12f))) {
            Heading(stringResource(R.string.style_atlas_claude_title), type, m)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Dot(if (session != null) AtlasColors.Lavender else null, m)
                Text(
                    session?.title ?: stringResource(R.string.style_atlas_claude_none),
                    style = type.state, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (session != null) LauncherColors.Chalk else LauncherColors.ChalkDim,
                )
            }
            Text(
                session?.status ?: stringResource(R.string.style_atlas_claude_none_sub),
                style = type.sub, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(top = m.d(3f)),
            )
            Spacer(Modifier.height(m.d(10f)))
            Hairline()
            Spacer(Modifier.height(m.d(8f)))
            TechRow(
                stringResource(R.string.style_atlas_tech_vpn),
                tech.tailscale ?: stringResource(R.string.style_atlas_tech_vpn_down),
                if (tech.tailscale != null) TechTone.OK else TechTone.UNKNOWN, type, m,
            )
            TechRow(
                stringResource(R.string.style_atlas_tech_wifi),
                tech.wifi ?: stringResource(R.string.style_atlas_tech_wifi_down),
                if (tech.wifi != null) TechTone.OK else TechTone.UNKNOWN, type, m,
            )
            TechRow(
                stringResource(R.string.style_atlas_tech_root),
                stringResource(
                    when (tech.root) {
                        TechTone.OK -> R.string.style_atlas_tech_root_locked
                        TechTone.WARNING -> R.string.style_atlas_tech_root_open
                        TechTone.UNKNOWN -> R.string.style_atlas_tech_root_unknown
                    },
                ),
                tech.root, type, m,
            )
        }
    }
}

/** A filled dot for a live state; a hollow one when there is nothing to report. */
@Composable
private fun Dot(color: Color?, m: AtlasMetrics) {
    Canvas(Modifier.padding(end = m.d(6f)).size(m.d(7f, 5.dp))) {
        if (color != null) drawCircle(color) else drawRing(LauncherColors.ChalkDim)
    }
}

@Composable
private fun TechRow(key: String, value: String, tone: TechTone, type: AtlasType, m: AtlasMetrics) {
    Row(Modifier.fillMaxWidth().padding(vertical = m.d(2f)), verticalAlignment = Alignment.CenterVertically) {
        Text(key, style = type.key, maxLines = 1)
        Box(Modifier.weight(1f).padding(start = m.d(6f)), contentAlignment = Alignment.CenterEnd) {
            FitWidth {
                Text(
                    value,
                    style = type.mono,
                    maxLines = 1,
                    softWrap = false,
                    color = when (tone) {
                        TechTone.OK -> LauncherColors.Teal
                        TechTone.WARNING -> LauncherColors.Vermilion
                        TechTone.UNKNOWN -> LauncherColors.ChalkDim
                    },
                )
            }
        }
    }
}

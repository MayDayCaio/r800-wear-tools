package dev.caio.watchlauncher

import android.view.HapticFeedbackConstants
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import dev.caio.watchlauncher.core.ChosenMascot
import dev.caio.watchlauncher.core.HomeStyle
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherType
import dev.caio.watchlauncher.core.MASCOT_GRID
import dev.caio.watchlauncher.core.MascotPose
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.RoundScreen
import dev.caio.watchlauncher.core.rotaryDetents
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The style switcher: one style per page, with its emblem, its name, one line that says what it
 * is, and either "EN USO" or a button to use it.
 *
 * - Bezel: one page per click, no wrap-around; it opens on the style in use.
 * - Touch: tap the middle to use the page's style, tap the name peeking above or below (64 px
 *   bands) or drag up and down to change page.
 * - The dots on the right rim are the pages: the large one is the page shown, the amber one the
 *   style in use.
 * - With [mascot], a page that says which mascot the styles draw ("Mascota", then "Tic" or the
 *   pack's name): tapping it goes to the next one ([onNextMascot]) and the switcher stays open.
 * - While a permission is missing there is one more page that asks for it again.
 *
 * Laid out on the 360-unit design screen (1 unit = 1 px on the SM-R800). Nothing animates at rest.
 * [frozenPosition] holds a page change part-way, for screenshots only.
 */
@Composable
fun StyleSwitcher(
    styles: List<HomeStyle>,
    currentKey: String,
    permissions: Permissions,
    onPick: (HomeStyle) -> Unit,
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier,
    frozenPosition: Float? = null,
    mascot: SwitcherEntry.Mascot? = null,
    onNextMascot: () -> Unit = {},
) {
    val entries = remember(styles, currentKey, permissions, mascot) { switcherEntries(styles, currentKey, permissions, mascot) }
    var rawIndex by rememberSaveable { mutableIntStateOf(initialSwitcherIndex(entries)) }
    // The permissions page disappears once everything is granted.
    val index = rawIndex.coerceIn(0, (entries.size - 1).coerceAtLeast(0))
    val position = remember { Animatable(index.toFloat()) }
    LaunchedEffect(index) { position.animateTo(index.toFloat(), tween(PAGE_MILLIS)) }

    val view = LocalView.current
    val latestEntries by rememberUpdatedState(entries)
    val latestOnPick by rememberUpdatedState(onPick)
    val latestOnRequestPermissions by rememberUpdatedState(onRequestPermissions)
    val latestOnNextMascot by rememberUpdatedState(onNextMascot)
    // Read from the state itself, not from this composition: two clicks can land within one frame.
    fun focused(): Int = rawIndex.coerceIn(0, (latestEntries.size - 1).coerceAtLeast(0))
    fun move(steps: Int) {
        val from = focused()
        val target = switcherMoved(from, steps, latestEntries.size)
        if (target != from) {
            rawIndex = target
            view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
        }
    }
    fun pick() {
        when (val entry = latestEntries.getOrNull(focused())) {
            is SwitcherEntry.Style -> {
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                latestOnPick(entry.style)
            }
            SwitcherEntry.Permissions -> latestOnRequestPermissions()
            is SwitcherEntry.Mascot -> if (entry.canChange) {
                view.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
                latestOnNextMascot()
            }
            null -> Unit
        }
    }

    val names = entries.map { entryName(it) }
    val previousLabel = stringResource(R.string.switcher_title)
    val positionLabel = stringResource(R.string.switcher_position, index + 1, entries.size)
    val inUse = stringResource(R.string.switcher_current)
    val noPacks = stringResource(R.string.switcher_mascot_no_packs)
    val change = stringResource(R.string.switcher_mascot_change)

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            .background(LauncherColors.Black)
            // The switcher ticks itself, and only when the page really changes (not at the two ends).
            .rotaryDetents(haptic = false) { step -> move(step) }
            .pointerInput(Unit) {
                detectTapGestures { tap ->
                    when (SwitcherLayout.zoneAt(tap.y / size.height * SwitcherLayout.DESIGN)) {
                        SwitcherZone.PREVIOUS -> move(-1)
                        SwitcherZone.NEXT -> move(+1)
                        SwitcherZone.PICK -> pick()
                    }
                }
            }
            .pointerInput(Unit) {
                var dragged = 0f
                detectVerticalDragGestures(onDragStart = { dragged = 0f }) { change, amount ->
                    change.consume()
                    dragged += amount / size.height * SwitcherLayout.DESIGN
                    val steps = SwitcherLayout.dragSteps(dragged)
                    if (steps != 0) {
                        move(steps)
                        dragged += steps * SwitcherLayout.DRAG_PER_STEP
                    }
                }
            }
            .semantics(mergeDescendants = true) {
                val entry = entries.getOrNull(index)
                contentDescription = "${names.getOrElse(index) { "" }}, $positionLabel"
                if (entry is SwitcherEntry.Style && entry.current) stateDescription = inUse
                if (entry is SwitcherEntry.Mascot && !entry.canChange) stateDescription = noPacks
                // The mascot page says what a double tap does: it changes the mascot, it does not "use" a page.
                if (entry is SwitcherEntry.Mascot && entry.canChange) onClick(label = change) { pick(); true }
                else onClick { pick(); true }
                customActions = listOfNotNull(
                    names.getOrNull(index - 1)?.let { CustomAccessibilityAction(it) { move(-1); true } },
                    names.getOrNull(index + 1)?.let { CustomAccessibilityAction(it) { move(+1); true } },
                )
            },
    ) {
        val system = LocalDensity.current
        val m = remember(maxWidth, system.density, system.fontScale) { SwitcherMetrics(minOf(maxWidth, maxHeight), system) }

        val at = frozenPosition ?: position.value
        val shown = at.roundToInt().coerceIn(0, (entries.size - 1).coerceAtLeast(0))
        val away = at - shown                                  // -0.5 .. 0.5 while a page change is under way
        val presence = (1f - 2f * abs(away)).coerceIn(0f, 1f)  // the page fades out to the midpoint and back in

        RimDots(entries, shown, m)

        // The names of the neighbours peek in from the top and the bottom; above the first page sits the title.
        val above = names.getOrNull(shown - 1)
        Peek(
            text = above ?: previousLabel,
            style = if (above != null) m.peek else m.title,
            caret = if (above != null) Caret.UP else null,
            top = true, alpha = presence, m = m,
        )
        names.getOrNull(shown + 1)?.let { Peek(text = it, style = m.peek, caret = Caret.DOWN, top = false, alpha = presence, m = m) }

        entries.getOrNull(shown)?.let { entry ->
            Box(
                Modifier.fillMaxSize().graphicsLayer {
                    alpha = presence
                    translationY = -away * m.px(PAGE_TRAVEL)
                },
            ) {
                Page(entry, names[shown], m)
            }
        }
    }
}

@Composable
private fun entryName(entry: SwitcherEntry): String = when (entry) {
    is SwitcherEntry.Style -> stringResource(entry.style.nameRes)
    SwitcherEntry.Permissions -> stringResource(R.string.switcher_permissions)
    is SwitcherEntry.Mascot -> stringResource(R.string.switcher_mascot_named, mascotLabel(entry))
}

/** "Tic", the pack's name, or "Nombre · falta idle" for a pack without its idle picture. */
@Composable
private fun mascotLabel(entry: SwitcherEntry.Mascot): String {
    val pack = entry.pack ?: return stringResource(R.string.switcher_mascot_tic)
    return if (pack.complete) pack.name else stringResource(R.string.switcher_mascot_incomplete, pack.name)
}

/** One page: emblem, name, the line about it, and its state or its button. */
@Composable
private fun BoxScope.Page(entry: SwitcherEntry, name: String, m: SwitcherMetrics) {
    if (entry is SwitcherEntry.Mascot) {
        MascotPage(entry, m)
        return
    }
    val current = entry is SwitcherEntry.Style && entry.current
    val card = when (entry) {
        is SwitcherEntry.Style -> styleCard(entry.style.key)
        else -> StyleCard(R.string.switcher_permissions_hint, StyleEmblem.LOCK)
    }
    Slot(EMBLEM_TOP, EMBLEM, m) {
        Canvas(Modifier.size(m.d(EMBLEM))) {
            val ink = if (current) LauncherColors.Amber else LauncherColors.Chalk
            drawEmblem(card.emblem, ink)
        }
    }
    Slot(NAME_TOP, NAME_HEIGHT, m) {
        BasicText(
            text = name,
            modifier = Modifier.size(m.d(TEXT_WIDTH), m.d(NAME_HEIGHT)),
            style = m.name,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            // A long name steps down before it is ever cut.
            autoSize = TextAutoSize.StepBased(minFontSize = m.nameFloor, maxFontSize = m.name.fontSize, stepSize = m.nameStep),
        )
    }
    if (card.descriptionRes != 0) {
        Slot(ABOUT_TOP, ABOUT_HEIGHT, m) {
            BasicText(
                text = stringResource(card.descriptionRes),
                modifier = Modifier.size(m.d(TEXT_WIDTH), m.d(ABOUT_HEIGHT)),
                style = m.about,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                autoSize = TextAutoSize.StepBased(minFontSize = m.aboutFloor, maxFontSize = m.about.fontSize, stepSize = m.aboutStep),
            )
        }
    }
    Slot(ACTION_TOP, ACTION_HEIGHT, m) {
        if (current) {
            // In use: a statement, not a button.
            Row(verticalAlignment = Alignment.CenterVertically) {
                Canvas(Modifier.size(m.d(IN_USE_DOT))) { drawCircle(LauncherColors.Amber) }
                Spacer(Modifier.width(m.d(IN_USE_GAP)))
                BasicText(stringResource(R.string.switcher_current), style = m.inUse, maxLines = 1)
            }
        } else {
            Canvas(Modifier.size(m.d(ACTION_WIDTH), m.d(ACTION_HEIGHT))) {
                val inset = m.px(1f)
                drawRoundRect(
                    color = LauncherColors.Amber,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - 2 * inset, size.height - 2 * inset),
                    cornerRadius = CornerRadius(size.height / 2f),
                    style = Stroke(m.px(2f)),
                )
            }
            BasicText(
                stringResource(if (entry is SwitcherEntry.Permissions) R.string.switcher_permissions_grant else R.string.switcher_use),
                style = m.action,
                maxLines = 1,
            )
        }
    }
}

/**
 * The mascot page: the chosen mascot itself where a style has its emblem (its idle picture,
 * still), "Mascota", which one it is, and "cambiar" while there is another to go to.
 */
@Composable
private fun BoxScope.MascotPage(entry: SwitcherEntry.Mascot, m: SwitcherMetrics) {
    Slot(EMBLEM_TOP, EMBLEM, m) {
        // 22 cells x 3 px = 66 px, inside the 72-unit emblem square.
        ChosenMascot(MascotPose.IDLE, { MASCOT_PREVIEW_FRAME }, pixelPx = (m.px(EMBLEM) / MASCOT_GRID).toInt().coerceAtLeast(1), animate = false)
    }
    Slot(NAME_TOP, NAME_HEIGHT, m) {
        BasicText(stringResource(R.string.switcher_mascot), Modifier.size(m.d(TEXT_WIDTH), m.d(NAME_HEIGHT)), style = m.name, maxLines = 1)
    }
    Slot(ABOUT_TOP, ABOUT_HEIGHT, m) {
        BasicText(
            text = mascotLabel(entry),
            modifier = Modifier.size(m.d(TEXT_WIDTH), m.d(ABOUT_HEIGHT)),
            style = m.about.copy(color = if (entry.pack == null || entry.pack.complete) LauncherColors.Chalk else LauncherColors.Vermilion),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            autoSize = TextAutoSize.StepBased(minFontSize = m.aboutFloor, maxFontSize = m.about.fontSize, stepSize = m.aboutStep),
        )
    }
    Slot(ACTION_TOP, ACTION_HEIGHT, m) {
        if (entry.canChange) {
            Canvas(Modifier.size(m.d(ACTION_WIDTH), m.d(ACTION_HEIGHT))) {
                val inset = m.px(1f)
                drawRoundRect(
                    color = LauncherColors.Amber,
                    topLeft = Offset(inset, inset),
                    size = Size(size.width - 2 * inset, size.height - 2 * inset),
                    cornerRadius = CornerRadius(size.height / 2f),
                    style = Stroke(m.px(2f)),
                )
            }
            BasicText(stringResource(R.string.switcher_mascot_change), style = m.action, maxLines = 1)
        } else {
            // Nothing to change to: a statement, not a button.
            BasicText(stringResource(R.string.switcher_mascot_no_packs), style = m.about, maxLines = 1)
        }
    }
}

/** A full-width band [height] design units tall whose top is [top] units from the top; content centred. */
@Composable
private fun BoxScope.Slot(top: Float, height: Float, m: SwitcherMetrics, content: @Composable BoxScope.() -> Unit) {
    Box(
        Modifier.align(Alignment.TopCenter).offset { IntOffset(0, m.px(top).roundToInt()) }.size(m.d(SwitcherLayout.DESIGN), m.d(height)),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

private enum class Caret { UP, DOWN }

/** The name of a neighbouring page in its band, with a small caret on the outer side. */
@Composable
private fun BoxScope.Peek(text: String, style: TextStyle, caret: Caret?, top: Boolean, alpha: Float, m: SwitcherMetrics) {
    val band = SwitcherLayout.PEEK_BAND
    Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha }) {
        Slot(if (top) PEEK_TEXT_INSET else SwitcherLayout.DESIGN - band, band - PEEK_TEXT_INSET, m) {
            BasicText(text, Modifier.size(m.d(PEEK_WIDTH), m.d(PEEK_HEIGHT)), style = style, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (caret != null) {
            Canvas(Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val tip = m.px(if (top) CARET_EDGE else SwitcherLayout.DESIGN - CARET_EDGE)
                val base = tip + m.px(if (top) CARET_RISE else -CARET_RISE)
                val half = m.px(CARET_HALF)
                drawLine(LauncherColors.ChalkDim, Offset(cx - half, base), Offset(cx, tip), m.px(1.5f), StrokeCap.Round)
                drawLine(LauncherColors.ChalkDim, Offset(cx, tip), Offset(cx + half, base), m.px(1.5f), StrokeCap.Round)
            }
        }
    }
}

/** One dot per page along the right rim. Size says which page is shown, amber which style is in use. */
@Composable
private fun RimDots(entries: List<SwitcherEntry>, shown: Int, m: SwitcherMetrics) {
    Canvas(Modifier.fillMaxSize()) {
        val center = Offset(size.width / 2f, size.height / 2f)
        val first = 90f - (entries.size - 1) * DOT_STEP_DEGREES / 2f
        entries.forEachIndexed { i, entry ->
            val current = entry is SwitcherEntry.Style && entry.current
            val at = RoundScreen.polar(center, m.px(DOT_RADIUS), first + i * DOT_STEP_DEGREES)
            val color = when {
                current -> LauncherColors.Amber
                i == shown -> LauncherColors.Chalk
                else -> LauncherColors.ChalkDim
            }
            drawCircle(color, radius = m.px(if (i == shown) 5f else 3f), center = at)
        }
    }
}

/** The emblems: line drawings on a 72-unit square, in [ink] with nothing filled but one small mark. */
private fun DrawScope.drawEmblem(emblem: StyleEmblem, ink: Color) {
    val u = size.minDimension / 72f
    val line = Stroke(2f * u, cap = StrokeCap.Round)
    val faint = ink.copy(alpha = 0.45f)
    fun p(x: Float, y: Float) = Offset(x * u, y * u)
    fun card(left: Float, top: Float, width: Float, height: Float, color: Color) =
        drawRoundRect(color, p(left, top), Size(width * u, height * u), CornerRadius(7f * u), style = line)
    when (emblem) {
        StyleEmblem.CARDS -> {
            // An open card and the two that wait under it.
            card(8f, 8f, 56f, 30f, ink)
            drawLine(ink, p(18f, 19f), p(38f, 19f), 2f * u, StrokeCap.Round)
            drawLine(faint, p(18f, 27f), p(30f, 27f), 2f * u, StrokeCap.Round)
            card(12f, 43f, 48f, 10f, faint)
            card(17f, 58f, 38f, 8f, ink.copy(alpha = 0.25f))
        }
        StyleEmblem.SKY -> {
            // The arc of the day with the sun on it, and a small constellation below.
            drawArc(faint, 200f, 140f, false, p(6f, 8f), Size(60f * u, 60f * u), style = line)
            drawCircle(ink, 4f * u, p(52.5f, 17f))
            val stars = listOf(p(18f, 44f), p(31f, 36f), p(43f, 50f), p(56f, 42f), p(36f, 62f))
            listOf(0 to 1, 1 to 2, 2 to 3, 2 to 4).forEach { (a, b) -> drawLine(faint, stars[a], stars[b], 1.5f * u, StrokeCap.Round) }
            stars.forEachIndexed { i, star -> drawCircle(ink, (if (i == 2) 3.2f else 2.2f) * u, star) }
        }
        StyleEmblem.DIAL -> {
            // The ring with the index at the top, a few apps on it, and the time in the middle.
            val c = p(36f, 36f)
            drawArc(faint, -90f + 16f, 360f - 32f, false, p(7f, 7f), Size(58f * u, 58f * u), style = Stroke(1.5f * u, cap = StrokeCap.Round))
            listOf(60f, 120f, 180f, 240f, 300f).forEach { drawCircle(ink, 3f * u, RoundScreen.polar(c, 29f * u, it)) }
            drawLine(ink, RoundScreen.polar(c, 24f * u, 0f), RoundScreen.polar(c, 34f * u, 0f), 3f * u, StrokeCap.Round)
            drawLine(ink, p(26f, 33f), p(46f, 33f), 3f * u, StrokeCap.Round)
            drawLine(faint, p(29f, 42f), p(43f, 42f), 2f * u, StrokeCap.Round)
        }
        StyleEmblem.PROMPT -> {
            // A prompt and its cursor.
            card(6f, 12f, 60f, 48f, faint)
            drawLine(ink, p(18f, 27f), p(28f, 36f), 2.5f * u, StrokeCap.Round)
            drawLine(ink, p(28f, 36f), p(18f, 45f), 2.5f * u, StrokeCap.Round)
            drawLine(ink, p(35f, 46f), p(51f, 46f), 2.5f * u, StrokeCap.Round)
        }
        StyleEmblem.LEAVES -> {
            // A leaf with its tabs down the side.
            card(8f, 8f, 44f, 56f, ink)
            drawLine(faint, p(18f, 22f), p(38f, 22f), 2f * u, StrokeCap.Round)
            drawLine(faint, p(18f, 31f), p(32f, 31f), 2f * u, StrokeCap.Round)
            listOf(14f, 30f, 46f).forEachIndexed { i, top ->
                drawLine(if (i == 0) ink else faint, p(58f, top), p(58f, top + 10f), 4f * u, StrokeCap.Round)
            }
        }
        StyleEmblem.COMPANION -> {
            // The face of the launcher's own little robot: head, antenna with its lamp, visor and eyes.
            drawRoundRect(ink, p(9f, 22f), Size(54f * u, 44f * u), CornerRadius(17f * u), style = line)
            drawLine(faint, p(36f, 22f), p(36f, 14f), 2f * u, StrokeCap.Round)
            drawCircle(ink, 4f * u, p(36f, 9f))
            drawRoundRect(faint, p(18f, 33f), Size(36f * u, 19f * u), CornerRadius(7f * u), style = line)
            drawLine(ink, p(29f, 40f), p(29f, 45f), 3f * u, StrokeCap.Round)
            drawLine(ink, p(43f, 40f), p(43f, 45f), 3f * u, StrokeCap.Round)
        }
        StyleEmblem.LOCK -> {
            drawArc(ink, 180f, 180f, false, p(24f, 12f), Size(24f * u, 28f * u), style = line)
            card(16f, 30f, 40f, 30f, ink)
            drawCircle(ink, 3f * u, p(36f, 45f))
        }
        StyleEmblem.PLAIN -> drawCircle(ink, 26f * u, p(36f, 36f), style = line)
    }
}

/** Sizes for one screen: design units to pixels, and text that honours a capped font scale. */
private class SwitcherMetrics(side: Dp, density: Density) {
    private val unit: Dp = side / SwitcherLayout.DESIGN
    private val unitPx: Float = with(density) { unit.toPx() }
    private val textScale = SwitcherLayout.textScale(density.fontScale)

    fun d(units: Float): Dp = unit * units
    fun px(units: Float): Float = unitPx * units

    // Through the density's own conversion: Compose scales large text less than small text above
    // 1.0, so dividing by the font scale would be wrong.
    private val type: (Float) -> TextUnit = { units -> with(density) { (units * unitPx * textScale).toSp() } }

    private fun sans(width: Float, weight: FontWeight) =
        TextStyle(fontFamily = LauncherType.sans(width), fontWeight = weight, textAlign = TextAlign.Center)

    // Sizes in design units (px on the watch); 1 sp = 1.875 px, so 22.5 is the 12 sp floor and 26 is 14 sp.
    val name = sans(NAME_WIDTH_AXIS, FontWeight.SemiBold).copy(fontSize = type(34f), color = LauncherColors.Chalk)
    val nameFloor = type(26f)
    val nameStep = type(2f)
    val about = sans(ABOUT_WIDTH_AXIS, FontWeight.Medium).copy(fontSize = type(ABOUT_SIZE), color = LauncherColors.ChalkDim)
    val aboutFloor = type(22.5f)
    val aboutStep = type(0.5f)
    val peek = sans(PEEK_WIDTH_AXIS, FontWeight.Medium).copy(fontSize = type(24f), color = LauncherColors.ChalkDim)
    val title = sans(LABEL_WIDTH_AXIS, FontWeight.SemiBold).copy(fontSize = type(24f), color = LauncherColors.ChalkDim, letterSpacing = type(2f))
    val action = sans(LABEL_WIDTH_AXIS, FontWeight.SemiBold).copy(fontSize = type(26f), color = LauncherColors.Amber)
    val inUse = sans(LABEL_WIDTH_AXIS, FontWeight.SemiBold).copy(fontSize = type(24f), color = LauncherColors.Amber, letterSpacing = type(1.5f))
}

// Radio Canada's width axis (75 condensed .. 100 normal) per line.
private const val NAME_WIDTH_AXIS = 84f
private const val ABOUT_WIDTH_AXIS = 80f
private const val PEEK_WIDTH_AXIS = 84f
private const val LABEL_WIDTH_AXIS = 92f
private const val ABOUT_SIZE = 26f

private const val PAGE_MILLIS = 180
/** Tic's idle loop opens with him looking ahead: the still the mascot page shows. */
private const val MASCOT_PREVIEW_FRAME = 0
private const val PAGE_TRAVEL = 56f

// Design units, top to bottom.
private const val PEEK_TEXT_INSET = 22f
private const val PEEK_WIDTH = 200f
private const val PEEK_HEIGHT = 34f
private const val CARET_EDGE = 12f
private const val CARET_RISE = 6f
private const val CARET_HALF = 8f
private const val EMBLEM_TOP = 72f
private const val EMBLEM = 72f
private const val NAME_TOP = 150f
private const val NAME_HEIGHT = 50f
private const val ABOUT_TOP = 195f
private const val ABOUT_HEIGHT = 32f
private const val TEXT_WIDTH = 292f
private const val ACTION_TOP = 236f
private const val ACTION_HEIGHT = 46f
private const val ACTION_WIDTH = 150f
private const val IN_USE_DOT = 8f
private const val IN_USE_GAP = 9f
private const val DOT_RADIUS = 169f
private const val DOT_STEP_DEGREES = 8f

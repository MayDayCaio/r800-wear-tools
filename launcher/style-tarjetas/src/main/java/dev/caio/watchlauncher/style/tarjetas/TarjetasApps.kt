package dev.caio.watchlauncher.style.tarjetas

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role as SemanticsRole
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.material3.Text
import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.TechState
import dev.caio.watchlauncher.core.rememberAppIcon

private const val SWITCHER_KEY = "style-switcher"

/**
 * The last card, opened: the focused name on top, one honeycomb page of tiles (3 + 4 + 3) and the
 * hint. The bezel moves [focus]; only the focused page is composed, so at most ten icons are
 * decoded and held at a time however many apps are installed.
 */
@Composable
internal fun AppsView(
    apps: List<AppInfo>,
    focus: Int,
    tech: TechState,
    ambient: Boolean,
    position: State<Float>,
    type: TarjetasType,
    labels: Labels,
    onOpen: (Int) -> Unit,
) {
    val entryCount = apps.size + 1
    val header = remember(apps, focus, labels) { appsHeader(apps, focus, labels) }
    val page = pageOf(focus)
    val pages = pageCount(entryCount)
    val headInteraction = remember { MutableInteractionSource() }
    val hintInteraction = remember { MutableInteractionSource() }

    Box(
        Modifier.fillMaxSize().graphicsLayer {
            // Fades in while the apps card grows into the whole screen.
            alpha = (position.value - (APPS_CARD - 1)).coerceIn(0f, 1f)
        },
    ) {
        // Name of the focused entry. The whole top band opens it: a large target for the bezel flow.
        Box(
            Modifier.fillMaxWidth().height(94.dp)
                .clickable(interactionSource = headInteraction, indication = null, role = SemanticsRole.Button) { onOpen(focus) },
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(Modifier.padding(top = 32.dp).width(232.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(header.label, style = type.mono, color = TarjetasColors.Muted, maxLines = 1, softWrap = false)
                Text(
                    header.name, Modifier.padding(top = 2.dp), style = type.appName, color = TarjetasColors.Text,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                )
            }
        }

        for (index in pageEntries(page, entryCount)) {
            val app = apps.getOrNull(index)
            val slot = index - page * PAGE_SIZE
            key(app?.key ?: SWITCHER_KEY) {
                Tile(
                    app = app,
                    name = app?.label ?: labels.switcher,
                    selected = index == focus,
                    live = app != null && isLive(app, tech),
                    ambient = ambient,
                    type = type,
                    onClick = { onOpen(index) },
                    // The touch cell is the whole grid pitch around the 60 px tile.
                    modifier = Modifier.offset(
                        x = (tileLeft(slot) - (TILE_PITCH_X - TILE_SIZE) / 2).dp,
                        y = (tileTop(slot) - (TILE_PITCH_Y - TILE_SIZE) / 2).dp,
                    ),
                )
            }
        }

        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(58.dp)
                .clickable(interactionSource = hintInteraction, indication = null, role = SemanticsRole.Button) { onOpen(focus) },
            contentAlignment = Alignment.TopCenter,
        ) {
            Text(
                stringResource(if (apps.isEmpty()) R.string.style_tarjetas_no_apps else R.string.style_tarjetas_hint_open),
                Modifier.padding(top = 2.dp).width(200.dp),
                style = type.mono, color = TarjetasColors.Muted, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            )
            if (pages > 1) PageDots(page, pages, Modifier.padding(top = 26.dp))
        }
    }
}

/** One dot per page under the hint; the current one in amber. Drawn only when there are several pages. */
@Composable
private fun PageDots(page: Int, pages: Int, modifier: Modifier = Modifier) {
    Spacer(
        modifier.width(120.dp).height(6.dp).drawBehind {
            val gap = 9.dp.toPx()
            val radius = 2.dp.toPx()
            var x = size.width / 2f - gap * (pages - 1) / 2f
            for (i in 0 until pages) {
                drawCircle(if (i == page) TarjetasColors.Amber else TarjetasColors.TileBorder, radius, Offset(x, size.height / 2f))
                x += gap
            }
        },
    )
}

/**
 * One round tile: the app's real icon (its initial while it loads or when it has none), or the
 * pile-of-cards glyph for the style switcher when [app] is null. The focused tile is the amber one.
 */
@Composable
private fun Tile(
    app: AppInfo?,
    name: String,
    selected: Boolean,
    live: Boolean,
    ambient: Boolean,
    type: TarjetasType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val icon = if (app != null) rememberAppIcon(app, 38.dp) else null
    val ink = if (selected) TarjetasColors.SelectedText else TarjetasColors.Soft
    Box(
        modifier
            .size(TILE_PITCH_X.dp, TILE_PITCH_Y.dp)
            .clickable(interactionSource = interaction, indication = null, role = SemanticsRole.Button, onClick = onClick)
            .semantics { contentDescription = name },
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(TILE_SIZE.dp)
                .graphicsLayer {
                    val scale = if (selected) 1.12f else 1f
                    scaleX = scale
                    scaleY = scale
                }
                .drawWithCache {
                    val radius = size.minDimension / 2f
                    val glowRadius = radius + 22.dp.toPx()
                    val glow = if (selected && !ambient) {
                        Brush.radialGradient(
                            0f to TarjetasColors.Glow.copy(alpha = 0.28f),
                            radius / glowRadius to TarjetasColors.Glow.copy(alpha = 0.28f),
                            1f to Color.Transparent,
                            radius = glowRadius,
                        )
                    } else {
                        null
                    }
                    val border = Stroke(if (selected) 1.5.dp.toPx() else 1.dp.toPx())
                    onDrawWithContent {
                        if (glow != null) drawCircle(glow, glowRadius)
                        if (!ambient) drawCircle(if (selected) TarjetasColors.SelectedFill else TarjetasColors.TileFill, radius)
                        drawCircle(
                            if (selected) TarjetasColors.Amber else TarjetasColors.TileBorder,
                            radius - border.width / 2f, style = border,
                        )
                        drawContent()
                        if (live) {
                            // The mock-up's "live" dot, top right, ringed in black.
                            val centre = Offset(size.width - 10.dp.toPx(), 10.dp.toPx())
                            drawCircle(Color.Black, 5.dp.toPx(), centre)
                            drawCircle(TarjetasColors.Ok, 3.dp.toPx(), centre)
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            when {
                app == null -> SwitcherGlyph(ink, Modifier.size(GlyphSize))
                icon != null -> Image(
                    bitmap = icon, contentDescription = null,
                    modifier = Modifier.size(38.dp).clip(CircleShape),
                    alpha = if (selected) 1f else 0.88f,
                )
                else -> Text(tileInitial(app), style = type.initial, color = ink, maxLines = 1)
            }
        }
    }
}

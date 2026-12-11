package dev.caio.watchlauncher.style.tarjetas

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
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

/** Width the focused name may take: the chord of the round screen where its first line sits. */
private val NAME_WIDTH = 224.dp

/**
 * The last card, opened: the time and the focused name on top, one page of tiles centred on the
 * screen (the 3 + 4 + 3 honeycomb when full) and the style switcher as a small button at the
 * bottom. The bezel moves [focus]; only the focused page is composed, so at most ten icons are
 * decoded and held at a time however many apps are installed.
 */
@Composable
internal fun AppsView(
    apps: List<AppInfo>,
    focus: Int,
    clock: String,
    tech: TechState,
    position: State<Float>,
    type: TarjetasType,
    labels: Labels,
    onOpen: (Int) -> Unit,
) {
    val header = remember(apps, focus, clock, labels) { appsHeader(apps, focus, clock, labels) }
    val page = pageOf(focus, apps.size)
    val headInteraction = remember { MutableInteractionSource() }
    val switcherInteraction = remember { MutableInteractionSource() }

    Box(
        Modifier.fillMaxSize().graphicsLayer {
            // Comes in from 92 % while the notices card slides out above.
            val p = position.value
            alpha = appsAlpha(p)
            val scale = appsScale(p)
            scaleX = scale
            scaleY = scale
        },
    ) {
        // The time, always first, and the name of the focused entry. The whole top band opens it:
        // a large target for the bezel flow (turn, then tap without aiming).
        Box(
            Modifier.fillMaxWidth().height(92.dp)
                .clickable(interactionSource = headInteraction, indication = null, role = SemanticsRole.Button) { onOpen(focus) },
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(Modifier.padding(top = 24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                // It carries the only clock of this screen: reading size, in the label's line box.
                Text(header.label, Modifier.lineBox(type.labelLarge), style = type.labelLarge, color = TarjetasColors.Soft, maxLines = 1, softWrap = false)
                // A long name steps down a size, then takes two lines; only then is it cut.
                val name = rememberFitted(header.name, NAME_WIDTH, type.appNameSizes, type.appNameTwo)
                Box(Modifier.width(NAME_WIDTH).height(46.dp), contentAlignment = Alignment.Center) {
                    Text(
                        name.text, Modifier.lineBox(name.style, name.lines), style = name.style, color = TarjetasColors.Text,
                        maxLines = name.lines, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    )
                }
            }
        }

        if (apps.isEmpty()) {
            Text(
                labels.noApps, Modifier.align(Alignment.TopCenter).padding(top = 160.dp).lineBox(type.title),
                style = type.title, color = TarjetasColors.Soft, maxLines = 1,
            )
        }
        val entries = pageApps(page, apps.size)
        val onPage = entries.last - entries.first + 1
        val size = tileSize(apps.size)
        for (index in entries) {
            val app = apps[index]
            val spot = tileSpot(index - entries.first, onPage, apps.size)
            key(app.key) {
                Tile(
                    app = app,
                    size = size,
                    selected = index == focus,
                    live = isLive(app, tech),
                    type = type,
                    onClick = { onOpen(index) },
                    // The touch cell is the whole grid pitch around the tile.
                    modifier = Modifier.offset(x = (spot.left - TILE_GAP_X / 2).dp, y = (spot.top - TILE_GAP_Y / 2).dp),
                )
            }
        }

        // The style switcher: out of the grid, always in the same place, last stop of the bezel.
        val switcherFocused = focus >= apps.size
        Box(
            Modifier.align(Alignment.TopCenter).offset(y = SWITCHER_BAND_TOP.dp).width(168.dp).height((DESIGN_SIZE.toInt() - SWITCHER_BAND_TOP).dp)
                .clickable(interactionSource = switcherInteraction, indication = null, role = SemanticsRole.Button) { onOpen(apps.size) }
                .semantics { contentDescription = labels.switcher },
            contentAlignment = Alignment.TopCenter,
        ) {
            Disc(
                selected = switcherFocused, live = false, glow = 12,
                modifier = Modifier.padding(top = (SWITCHER_CENTRE_Y - SWITCHER_SIZE / 2 - SWITCHER_BAND_TOP).dp).size(SWITCHER_SIZE.dp),
            ) {
                SwitcherGlyph(if (switcherFocused) TarjetasColors.SelectedText else TarjetasColors.Soft, Modifier.size(20.dp))
            }
        }
    }
}

/**
 * A round tile ground: navy with a hairline, or amber-ringed, lit and 12 % larger when
 * [selected]. [live] adds the green dot of the mock-up, top right.
 */
@Composable
private fun Disc(selected: Boolean, live: Boolean, glow: Int, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .graphicsLayer {
                val scale = if (selected) 1.12f else 1f
                scaleX = scale
                scaleY = scale
            }
            .drawWithCache {
                val radius = size.minDimension / 2f
                val glowRadius = radius + glow.dp.toPx()
                val edge = radius / glowRadius
                val halo = if (selected) {
                    // The soft halo of the mock-up: strongest at the rim, gone a few pixels out.
                    Brush.radialGradient(
                        0f to TarjetasColors.Glow.copy(alpha = 0.22f),
                        edge to TarjetasColors.Glow.copy(alpha = 0.22f),
                        edge + (1f - edge) * 0.45f to TarjetasColors.Glow.copy(alpha = 0.06f),
                        1f to Color.Transparent,
                        radius = glowRadius,
                    )
                } else {
                    null
                }
                val border = Stroke(if (selected) 2.dp.toPx() else 1.dp.toPx())
                onDrawWithContent {
                    if (halo != null) drawCircle(halo, glowRadius)
                    drawCircle(if (selected) TarjetasColors.SelectedFill else TarjetasColors.TileFill, radius)
                    drawCircle(if (selected) TarjetasColors.Amber else TarjetasColors.TileBorder, radius - border.width / 2f, style = border)
                    drawContent()
                    if (live) {
                        val centre = Offset(size.width - 10.dp.toPx(), 10.dp.toPx())
                        drawCircle(Color.Black, 5.dp.toPx(), centre)
                        drawCircle(TarjetasColors.Ok, 3.dp.toPx(), centre)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) { content() }
}

/**
 * One app: its real icon, in its own colours, or its initial while the icon loads or when it has
 * none. The focus is told by the amber ring and the size, not by dimming the others.
 */
@Composable
private fun Tile(
    app: AppInfo,
    size: Int,
    selected: Boolean,
    live: Boolean,
    type: TarjetasType,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val interaction = remember { MutableInteractionSource() }
    val iconSize = size * 2 / 3
    val icon = rememberAppIcon(app, iconSize.dp)
    Box(
        modifier
            .size((size + TILE_GAP_X).dp, (size + TILE_GAP_Y).dp)
            .clickable(interactionSource = interaction, indication = null, role = SemanticsRole.Button, onClick = onClick)
            .semantics { contentDescription = app.label },
        contentAlignment = Alignment.Center,
    ) {
        Disc(selected, live, glow = 18, modifier = Modifier.size(size.dp)) {
            if (icon != null) {
                Image(
                    bitmap = icon, contentDescription = null,
                    modifier = Modifier.size(iconSize.dp).clip(CircleShape).drawWithContent {
                        drawContent()
                        // A hairline of light so a white icon does not melt into the tile, nor a dark one.
                        drawCircle(TarjetasColors.IconRing, this.size.minDimension / 2f - 0.5.dp.toPx(), style = Stroke(1.dp.toPx()))
                    },
                    alpha = if (selected) 1f else 0.85f,
                )
            } else {
                Text(tileInitial(app), style = type.initial, color = if (selected) TarjetasColors.SelectedText else TarjetasColors.Soft, maxLines = 1)
            }
        }
    }
}

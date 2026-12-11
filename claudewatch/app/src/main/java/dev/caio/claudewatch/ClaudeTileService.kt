package dev.caio.claudewatch

import androidx.concurrent.futures.CallbackToFutureAdapter
import androidx.wear.protolayout.ActionBuilders
import androidx.wear.protolayout.ColorBuilders.argb
import androidx.wear.protolayout.DimensionBuilders.dp
import androidx.wear.protolayout.DimensionBuilders.expand
import androidx.wear.protolayout.DimensionBuilders.sp
import androidx.wear.protolayout.LayoutElementBuilders
import androidx.wear.protolayout.ModifiersBuilders
import androidx.wear.protolayout.ResourceBuilders
import androidx.wear.protolayout.TimelineBuilders
import androidx.wear.tiles.RequestBuilders
import androidx.wear.tiles.TileBuilders
import androidx.wear.tiles.TileService
import com.google.common.util.concurrent.ListenableFuture
import kotlin.concurrent.thread

/**
 * Tile with the session that needs the user most: its status, its title, and the whole face as
 * the tap target that opens the app on it. The alert service asks for a refresh when the summary
 * changes; without it the tile refreshes on its own every few minutes.
 */
class ClaudeTileService : TileService() {

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        CallbackToFutureAdapter.getFuture { completer ->
            thread(name = "claude-tile") {
                try {
                    val ui = Bridge.snapshot(this)
                    completer.set(tile(glance(ui.link, ui.state, ui.now())))
                } catch (e: Throwable) {
                    completer.setException(e)
                }
            }
            "claude-tile"
        }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest,
    ): ListenableFuture<ResourceBuilders.Resources> =
        CallbackToFutureAdapter.getFuture { completer ->
            completer.set(ResourceBuilders.Resources.Builder().setVersion(RESOURCES_VERSION).build())
            "claude-tile-resources"
        }

    private fun tile(glance: Glance): TileBuilders.Tile {
        val accent = if (glance.urgent) AMBER else DIM

        // A short amber rule above the title: the same mark the app puts on the selected row.
        val rule = LayoutElementBuilders.Box.Builder()
            .setWidth(dp(if (glance.urgent) 28f else 14f)).setHeight(dp(2f))
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setBackground(ModifiersBuilders.Background.Builder().setColor(argb(accent)).build())
                    .build(),
            )
            .build()

        val column = LayoutElementBuilders.Column.Builder()
            .setWidth(dp(150f))
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(text(Texts.APP.lowercase(), 12f, FAINT, 1, italic = false, spacing = 0.12f))
            .addContent(spacer(10f))
            .addContent(rule)
            .addContent(spacer(10f))
            .addContent(text(glance.headline, 20f, CHALK, 2, italic = true))
            .addContent(spacer(6f))
            .addContent(text(glance.detail, 13f, accent, 2, italic = false))
            .build()

        val launch = ActionBuilders.AndroidActivity.Builder()
            .setPackageName(packageName)
            .setClassName(MainActivity::class.java.name)
        glance.sessionId?.let {
            launch.addKeyToExtraMapping(EXTRA_SESSION, ActionBuilders.AndroidStringExtra.Builder().setValue(it).build())
        }

        val root = LayoutElementBuilders.Box.Builder()
            .setWidth(expand()).setHeight(expand())
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setClickable(
                        ModifiersBuilders.Clickable.Builder()
                            .setId(TILE_OPEN_ID)
                            .setOnClick(ActionBuilders.LaunchAction.Builder().setAndroidActivity(launch.build()).build())
                            .build(),
                    )
                    .build(),
            )
            .addContent(column)
            .build()

        return TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            .setFreshnessIntervalMillis(FRESHNESS_MS)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(root))
            .build()
    }

    private fun spacer(height: Float) = LayoutElementBuilders.Spacer.Builder().setHeight(dp(height)).build()

    private fun text(value: String, size: Float, color: Int, lines: Int, italic: Boolean, spacing: Float = 0f) =
        LayoutElementBuilders.Text.Builder()
            .setText(value)
            .setMaxLines(lines)
            .setMultilineAlignment(LayoutElementBuilders.TEXT_ALIGN_CENTER)
            .setOverflow(LayoutElementBuilders.TEXT_OVERFLOW_ELLIPSIZE)
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder()
                    .setSize(sp(size))
                    .setColor(argb(color))
                    .setItalic(italic)
                    .setLetterSpacing(androidx.wear.protolayout.DimensionBuilders.em(spacing))
                    .build(),
            )
            .build()

    private companion object {
        const val RESOURCES_VERSION = "1"
        const val TILE_OPEN_ID = "open"

        // A refresh every 5 minutes covers the time the alert service is off.
        const val FRESHNESS_MS = 5 * 60 * 1000L

        const val CHALK = 0xFFF4F1EA.toInt()
        const val DIM = 0xFF8F93A8.toInt()
        const val FAINT = 0xFF5D6072.toInt()
        const val AMBER = 0xFFFFB21E.toInt()
    }
}

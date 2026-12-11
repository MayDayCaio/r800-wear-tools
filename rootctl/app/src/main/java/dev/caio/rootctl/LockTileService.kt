package dev.caio.rootctl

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

/** Tile state, kept apart from Android types so it can be unit tested. */
enum class TileState { LOCKED, OPEN, NO_SHELL }

/** What the button offers: lock when open, open when locked, nothing without a shell. */
fun tileTapLocks(state: TileState): Boolean? = when (state) {
    TileState.OPEN -> true
    TileState.LOCKED -> false
    TileState.NO_SHELL -> null
}

const val TILE_LOCK_ID = "lock"
const val TILE_UNLOCK_ID = "unlock"
const val TILE_REFRESH_ID = "refresh"

/** The button id says what the user saw on it, so the tap means that and nothing else. */
fun tileButtonId(state: TileState): String = when (tileTapLocks(state)) {
    true -> TILE_LOCK_ID
    false -> TILE_UNLOCK_ID
    null -> TILE_REFRESH_ID
}

/** What a clicked id does: true locks, false unlocks, null (refresh, no tap, unknown id) only reads. */
fun tileClickLocks(clickedId: String?): Boolean? = when (clickedId) {
    TILE_LOCK_ID -> true
    TILE_UNLOCK_ID -> false
    else -> null
}

/**
 * Tile with the network root state and one button to change it. A tap reloads the tile
 * (LoadAction); the request carries the clicked id, and the action runs before the new layout.
 * The tile on screen can be minutes old, so the action comes from the id of the button the
 * user tapped, never from the state read now: "Lock" on a stale tile must not unlock.
 */
class LockTileService : TileService() {

    override fun onTileRequest(requestParams: RequestBuilders.TileRequest): ListenableFuture<TileBuilders.Tile> =
        CallbackToFutureAdapter.getFuture { completer ->
            thread(name = "lock-tile") {
                try {
                    completer.set(tile(applyTap(requestParams.currentState.lastClickableId)))
                } catch (e: Throwable) {
                    completer.setException(e)
                }
            }
            "lock-tile"
        }

    override fun onTileResourcesRequest(
        requestParams: RequestBuilders.ResourcesRequest,
    ): ListenableFuture<ResourceBuilders.Resources> =
        CallbackToFutureAdapter.getFuture { completer ->
            completer.set(ResourceBuilders.Resources.Builder().setVersion(RESOURCES_VERSION).build())
            "lock-tile-resources"
        }

    private fun applyTap(clickedId: String?): TileState {
        val lock = NetworkLock()
        try {
            when (tileClickLocks(clickedId)) {
                true -> lock.lock()
                false -> lock.unlock()
                // No tap or "Refresh": put the lock back if the user chose it and it is missing
                // (after a reboot, when the boot worker has not got in yet).
                null -> lock.applyIfWanted()
            }
        } catch (e: Exception) {
            // The read below shows what is really in place.
        }
        return try {
            if (lock.isLocked()) TileState.LOCKED else TileState.OPEN
        } catch (e: Exception) {
            TileState.NO_SHELL
        }
    }

    private fun tile(state: TileState): TileBuilders.Tile {
        val status = getString(
            when (state) {
                TileState.LOCKED -> R.string.toggle_locked
                TileState.OPEN -> R.string.toggle_open
                TileState.NO_SHELL -> R.string.shell_unavailable
            },
        )
        val action = when (tileTapLocks(state)) {
            true -> getString(R.string.tile_lock)
            false -> getString(R.string.tile_open)
            null -> getString(R.string.refresh)
        }
        val accent = if (state == TileState.LOCKED) 0xFF8AB4F8.toInt() else 0xFFF6AE2D.toInt()

        val button = LayoutElementBuilders.Box.Builder()
            .setWidth(dp(120f)).setHeight(dp(48f))
            .setModifiers(
                ModifiersBuilders.Modifiers.Builder()
                    .setBackground(
                        ModifiersBuilders.Background.Builder()
                            .setColor(argb(accent))
                            .setCorner(ModifiersBuilders.Corner.Builder().setRadius(dp(24f)).build())
                            .build(),
                    )
                    .setClickable(
                        ModifiersBuilders.Clickable.Builder()
                            .setId(tileButtonId(state))
                            .setOnClick(ActionBuilders.LoadAction.Builder().build())
                            .build(),
                    )
                    .build(),
            )
            .addContent(text(action, 16f, 0xFF000000.toInt()))
            .build()

        val column = LayoutElementBuilders.Column.Builder()
            .setHorizontalAlignment(LayoutElementBuilders.HORIZONTAL_ALIGN_CENTER)
            .addContent(text(getString(R.string.toggle_label), 14f, 0xFFBDC1C6.toInt()))
            .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(4f)).build())
            .addContent(text(status, 20f, accent))
            .addContent(LayoutElementBuilders.Spacer.Builder().setHeight(dp(12f)).build())
            .addContent(button)
            .build()

        val root = LayoutElementBuilders.Box.Builder()
            .setWidth(expand()).setHeight(expand())
            .addContent(column)
            .build()

        return TileBuilders.Tile.Builder()
            .setResourcesVersion(RESOURCES_VERSION)
            .setFreshnessIntervalMillis(FRESHNESS_MS)
            .setTileTimeline(TimelineBuilders.Timeline.fromLayoutElement(root))
            .build()
    }

    private fun text(value: String, size: Float, color: Int) =
        LayoutElementBuilders.Text.Builder()
            .setText(value)
            .setMaxLines(2)
            .setFontStyle(
                LayoutElementBuilders.FontStyle.Builder().setSize(sp(size)).setColor(argb(color)).build(),
            )
            .build()

    private companion object {
        const val RESOURCES_VERSION = "1"

        // Refresh every 5 minutes so a change from the Mac app shows up, and so the stored
        // choice is applied again if the boot worker has not managed to.
        const val FRESHNESS_MS = 5 * 60 * 1000L
    }
}

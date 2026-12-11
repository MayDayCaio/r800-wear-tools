package dev.caio.watchlauncher.core

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.ui.Modifier

/**
 * One selectable home screen. Each style module exposes exactly one `object` implementing this,
 * and the app lists it in its registry.
 */
interface HomeStyle {
    /** Stable id, lowercase ascii. The user's choice is persisted by this key: never change it. */
    val key: String

    /** Spanish display name shown in the style switcher. */
    @get:StringRes
    val nameRes: Int

    /**
     * The whole screen: the day view and the style's own apps view.
     *
     * The host already provides the theme, a black window, back-press handling and the long-press
     * that opens the style switcher. The style must fill [modifier], handle the bezel itself
     * (see [rotaryDetents]) and offer [LauncherActions.openStyleSwitcher] as an entry of its apps view.
     */
    @Composable
    fun Content(state: LauncherState, actions: LauncherActions, modifier: Modifier)
}

/** What a style can ask the host to do. All functions are safe to call from the main thread. */
@Stable
interface LauncherActions {
    /** Starts [app] and counts the launch. */
    fun launch(app: AppInfo)

    /** Shows the style switcher over the home. */
    fun openStyleSwitcher()

    /** Asks for the missing runtime permissions (calendar, activity recognition). */
    fun requestPermissions()

    /** Re-reads every source now (apps, calendar, network, root; weather within its 30 min budget). */
    fun refresh()
}

package dev.caio.watchlauncher

import android.content.Context
import dev.caio.watchlauncher.core.HomeStyle
import dev.caio.watchlauncher.style.atlas.AtlasStyle
import dev.caio.watchlauncher.style.companero.CompaneroStyle
import dev.caio.watchlauncher.style.constelacion.ConstelacionStyle
import dev.caio.watchlauncher.style.dial.DialStyle
import dev.caio.watchlauncher.style.tarjetas.TarjetasStyle
import dev.caio.watchlauncher.style.terminal.TerminalStyle

/** The home styles the user can pick, in the order the switcher lists them. */
object StyleRegistry {
    val styles: List<HomeStyle> = listOf(TarjetasStyle, ConstelacionStyle, DialStyle, TerminalStyle, AtlasStyle, CompaneroStyle)

    /** The style saved under [key]; the first one when nothing was chosen yet or the key is gone. */
    fun resolve(key: String?, from: List<HomeStyle> = styles): HomeStyle =
        from.firstOrNull { it.key == key } ?: from.first()
}

/** What the launcher remembers between runs. */
class LauncherPrefs(context: Context) {
    private val prefs = context.getSharedPreferences("launcher", Context.MODE_PRIVATE)

    var styleKey: String?
        get() = prefs.getString("style", null)
        set(value) = prefs.edit().putString("style", value).apply()

    /** The mascot the styles draw: "tic" or a pack's folder name (see MascotPackStore); null = never chosen = Tic. */
    var mascot: String?
        get() = prefs.getString("mascot", null)
        set(value) = prefs.edit().putString("mascot", value).apply()

    /** True once the first-run permission request has been shown; it is never repeated unasked. */
    var permissionsAsked: Boolean
        get() = prefs.getBoolean("permissions_asked", false)
        set(value) = prefs.edit().putBoolean("permissions_asked", value).apply()
}

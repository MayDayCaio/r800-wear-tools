package dev.caio.watchlauncher

import androidx.annotation.StringRes
import dev.caio.watchlauncher.core.HomeStyle
import dev.caio.watchlauncher.core.MascotPackInfo
import dev.caio.watchlauncher.core.Permissions
import dev.caio.watchlauncher.core.resolveMascotChoice

/** One page of the style switcher. */
sealed interface SwitcherEntry {
    /** A home style; [current] marks the one in use. */
    data class Style(val style: HomeStyle, val current: Boolean) : SwitcherEntry

    /** Asks again for the runtime permissions; only listed while one is missing. */
    data object Permissions : SwitcherEntry

    /**
     * The mascot the styles draw: [pack] is the chosen custom pack, null = Tic. A tap goes to the
     * next one (Tic, then the packs found on the watch) while [canChange], that is, while there is a pack.
     */
    data class Mascot(val pack: MascotPackInfo?, val canChange: Boolean) : SwitcherEntry
}

/** The mascot page for the saved choice [saved] among the [packs] on the watch. A pack no longer there shows Tic. */
fun mascotEntry(saved: String?, packs: List<MascotPackInfo>): SwitcherEntry.Mascot =
    SwitcherEntry.Mascot(resolveMascotChoice(saved, packs), canChange = packs.isNotEmpty())

/** The small drawing that stands for a style in the switcher. */
enum class StyleEmblem { CARDS, SKY, DIAL, PROMPT, LEAVES, COMPANION, PLAIN, LOCK }

/** How the switcher presents a style: one line that says what it is, and its emblem. 0 = no line. */
data class StyleCard(@param:StringRes val descriptionRes: Int, val emblem: StyleEmblem)

/** The card of the style saved under [key]. A style nobody described yet still gets a plain card. */
fun styleCard(key: String): StyleCard = when (key) {
    "tarjetas" -> StyleCard(R.string.switcher_about_tarjetas, StyleEmblem.CARDS)
    "constelacion" -> StyleCard(R.string.switcher_about_constelacion, StyleEmblem.SKY)
    "dial" -> StyleCard(R.string.switcher_about_dial, StyleEmblem.DIAL)
    "terminal" -> StyleCard(R.string.switcher_about_terminal, StyleEmblem.PROMPT)
    "atlas" -> StyleCard(R.string.switcher_about_atlas, StyleEmblem.LEAVES)
    "companero" -> StyleCard(R.string.switcher_about_companero, StyleEmblem.COMPANION)
    else -> StyleCard(0, StyleEmblem.PLAIN)
}

/** The pages in order: every style, the [mascot] page if given, then the permissions page while a permission is missing. */
fun switcherEntries(styles: List<HomeStyle>, currentKey: String, permissions: Permissions, mascot: SwitcherEntry.Mascot? = null): List<SwitcherEntry> =
    styles.map { SwitcherEntry.Style(it, it.key == currentKey) } +
        listOfNotNull(mascot) +
        if (permissions.allGranted) emptyList() else listOf(SwitcherEntry.Permissions)

/** The page the switcher opens on: the style in use, or the first one. */
fun initialSwitcherIndex(entries: List<SwitcherEntry>): Int =
    entries.indexOfFirst { it is SwitcherEntry.Style && it.current }.coerceAtLeast(0)

/** [index] after [steps] bezel clicks (+ is clockwise, towards the end). The list has two ends: no wrap-around. */
fun switcherMoved(index: Int, steps: Int, count: Int): Int =
    if (count <= 0) 0 else (index + steps).coerceIn(0, count - 1)

/** What a tap does, by where it lands. */
enum class SwitcherZone { PREVIOUS, PICK, NEXT }

/** Geometry of the switcher on the 360-unit design screen (1 unit = 1 px on the SM-R800). */
object SwitcherLayout {
    const val DESIGN = 360f

    /** The bands of the neighbouring names, top and bottom: 64 units, the touch floor of this watch. */
    const val PEEK_BAND = 64f

    /** Finger travel that counts as one bezel click when dragging up or down. */
    const val DRAG_PER_STEP = 56f

    /** The zone under a tap at [y] design units from the top. */
    fun zoneAt(y: Float): SwitcherZone = when {
        y < PEEK_BAND -> SwitcherZone.PREVIOUS
        y >= DESIGN - PEEK_BAND -> SwitcherZone.NEXT
        else -> SwitcherZone.PICK
    }

    /** System font scale the switcher honours: it never shrinks text, and grows it up to 15 %. */
    fun textScale(fontScale: Float): Float = if (fontScale.isNaN()) 1f else fontScale.coerceIn(1f, 1.15f)

    /**
     * Whole steps in [dragged] design units of vertical drag: dragging up (negative) goes to the
     * next page, like pushing a list. The sign of the result is the step direction.
     */
    fun dragSteps(dragged: Float): Int = (-dragged / DRAG_PER_STEP).toInt()
}

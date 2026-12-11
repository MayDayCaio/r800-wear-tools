package dev.caio.watchlauncher.style.companero

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import dev.caio.watchlauncher.core.LauncherType
import dev.caio.watchlauncher.core.MascotPalette
import kotlin.math.roundToInt

/** The palette as Compose colours. The numbers and their contrast live in [CompaneroColors]. */
internal object Ink {
    val Cream = Color(CompaneroColors.CREAM)
    val Clay = Color(CompaneroColors.CLAY)
    val Terracotta = Color(CompaneroColors.TERRACOTTA)
    val Ember = Color(CompaneroColors.EMBER)
    val Earth = Color(CompaneroColors.EARTH)
    val Umber = Color(CompaneroColors.UMBER)
    val Ambient = Color(CompaneroColors.AMBIENT)
    val Amber = Color(CompaneroColors.AMBER)
    /** Behind the selected row: dark enough that cream text on it keeps its contrast. */
    val Bed = Color(0xFF2B1810)
    /** Light of the desk lamp. */
    val Glow = Color(0xFFFFD9A8)

    /**
     * The mascot of this style: an amber shell, a dark brown visor and cream eyes. Its lamp, its
     * chest light and whatever it holds or says are cream too, so they read on the amber.
     */
    val Mascot = MascotPalette(
        body = Amber, accent = Cream, shade = Color(0xFFA36A34), eye = Cream, light = Color.White, ink = Color(0xFF24140C),
    )

    /** Always-on, see [ambientSprite]: a dim contour, darker limbs, a brown visor, eyes and marks a little brighter. */
    val AmbientLine = Ambient
    val AmbientLimb = Umber
    val AmbientVisor = Earth
    val AmbientEye = Clay
    val AmbientMark = Color(0xFFC07A4C)
}

/** Sizes for one screen: design units (1/360 of the side) to pixels, and text with a capped font scale. */
internal class Metrics(val sidePx: Float, private val density: Density) {
    /** Real pixels per design unit: 1 on the watch. */
    val k: Float = sidePx / CompaneroLayout.DESIGN
    val textScale: Float = CompaneroLayout.textScale(density.fontScale)

    fun px(units: Float): Float = units * k
    fun dp(units: Float): Dp = with(density) { (units * k).toDp() }

    /** Whole pixels per cell of pixel art that is [units] wide by design. */
    fun cell(units: Int): Int = (units * k).roundToInt().coerceAtLeast(1)

    private fun sp(px: Float): TextUnit = with(density) { px.toSp() }

    /** The text role [name] of [CompaneroType]. Only the clock ignores the font scale. */
    fun type(name: String, color: Color, width: Float = 90f, scaled: Boolean = true, weight: Int? = null): TextStyle {
        val role = CompaneroType.size(name)
        val px = role.px * k * if (scaled) textScale else 1f
        return TextStyle(
            color = color,
            fontFamily = LauncherType.sans(width),
            fontWeight = FontWeight(weight ?: role.weight),
            fontSize = sp(px),
            lineHeight = sp(px * 1.12f),
            fontFeatureSettings = LauncherType.TABULAR_FIGURES,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Pixel art: furniture around the mascot and the icons of the day. '#' is ink, '+' is accent, '=' a second ink.
// ---------------------------------------------------------------------------------------------

private const val MOON_SIDE = 6

internal object Sprites {
    /** A table lamp with a shade, a thin stem and a foot: '#' shade, '+' the rim the light comes from, '=' stem and foot. */
    val LAMP = arrayOf(
        "..###..",
        ".#####.",
        ".#####.",
        "#######",
        "+++++++",
        "...=...",
        "...=...",
        "...=...",
        "..===..",
    )

    /** A mug seen from the side, its handle on the right. */
    val MUG = arrayOf(
        "####..",
        "#####.",
        "####.#",
        "#####.",
        "####..",
    )
    val STEAM = arrayOf(arrayOf(".+..", "..+.", ".+.."), arrayOf("..+.", ".+..", "..+."))

    /** A speech bubble with three dots, its tail towards the mascot's head on its right: it waits for an answer. */
    val BUBBLE = arrayOf(
        ".#######.",
        "#########",
        "##.#.#.##",
        "#########",
        ".#######.",
        "......##.",
        ".......#.",
    )

    /** The same bubble as a contour, for the always-on screen: '+' its three dots. */
    val BUBBLE_OUTLINE = arrayOf(
        ".#######.",
        "#.......#",
        "#.+.+.+.#",
        "#.......#",
        ".#####..#",
        "......#.#",
        ".......#.",
    )

    /** The canopy of an umbrella; the mascot's own antenna is its handle. */
    val UMBRELLA = arrayOf(
        ".....#######.....",
        "..#############..",
        ".###############.",
        "#################",
        "#...#...#...#...#",
    )

    /** A waning crescent: a disc with a smaller disc bitten out of its right side. */
    val MOON: Array<String> = Array(MOON_SIDE) { y ->
        String(CharArray(MOON_SIDE) { x ->
            val cx = x + 0.5f
            val cy = y + 0.5f
            val half = MOON_SIDE / 2f
            val inDisc = (cx - half) * (cx - half) + (cy - half) * (cy - half) <= half * half
            val bitten = (cx - half * 1.55f) * (cx - half * 1.55f) + (cy - half * 0.8f) * (cy - half * 0.8f) <= half * half * 0.72f
            if (inDisc && !bitten) '#' else '.'
        })
    }

    private val CLOUD = arrayOf("...##....", "..####.#.", ".########", "#########", ".#######.")

    private fun under(vararg rows: String): Array<String> = arrayOf(*CLOUD, *rows)

    fun day(icon: DayIcon): Array<String> = when (icon) {
        DayIcon.SUN -> arrayOf(
            "....+....", ".+.....+.", "...###...", "..#####..", "+.#####.+", "..#####..", "...###...", ".+.....+.", "....+....",
        )
        DayIcon.MOON -> arrayOf(
            "...####..", "..###....", ".###.....", ".###.....", ".###.....", ".####...#", "..######.", "...####..", ".........",
        )
        DayIcon.CLOUD -> arrayOf(".........", ".........", *CLOUD, ".........", ".........")
        DayIcon.RAIN -> under(".........", ".+..+..+.", "+..+..+..", ".........")
        DayIcon.SNOW -> under(".........", ".+..+..+.", ".........", "..+..+...")
        DayIcon.STORM -> under("....++...", "...++....", "....++...", "...+.....")
        DayIcon.FOG -> arrayOf(
            ".........", ".#######.", ".........", "###.#####", ".........", ".######.#", ".........", "..#####..", ".........",
        )
        DayIcon.BATTERY -> arrayOf(
            ".........", ".........", "########.", "#......##", "#......##", "#......##", "########.", ".........", ".........",
        )
        DayIcon.BOLT -> arrayOf(
            ".....++..", "....++...", "...++....", "..+++++..", "....++...", "...++....", "..++.....", ".+.......", ".........",
        )
        // A boot seen from the side, its sole in the accent colour.
        DayIcon.STEPS -> arrayOf(
            ".........", "..###....", "..###....", "..###....", "..####...", "..######.", "..#######", ".++++++++", ".........",
        )
    }

    /** Two by two tiles: the style switcher. */
    val TILES = arrayOf("###.+++", "###.+++", "###.+++", ".......", "+++.###", "+++.###", "+++.###")
}

/** Draws [rows] with square cells of [cell] whole pixels, top-left at [origin] (snapped to pixels). */
internal fun DrawScope.sprite(rows: Array<String>, cell: Int, origin: Offset, ink: Color, accent: Color = ink, second: Color = ink) {
    val left = origin.x.roundToInt().toFloat()
    val top = origin.y.roundToInt().toFloat()
    rows.forEachIndexed { y, row ->
        var x = 0
        while (x < row.length) {
            val c = row[x]
            var end = x + 1
            while (end < row.length && row[end] == c) end++
            if (c != '.') {
                drawRect(
                    color = when (c) { '+' -> accent; '=' -> second; else -> ink },
                    topLeft = Offset(left + x * cell, top + y * cell),
                    size = Size(((end - x) * cell).toFloat(), cell.toFloat()),
                )
            }
            x = end
        }
    }
}

/** Draws an [ambientSprite] with square cells of [cell] whole pixels from the canvas' top-left corner. */
internal fun DrawScope.ambientMascot(rows: List<String>, cell: Int) {
    rows.forEachIndexed { y, row ->
        var x = 0
        while (x < row.length) {
            val c = row[x]
            var end = x + 1
            while (end < row.length && row[end] == c) end++
            if (c != AmbientCell.EMPTY) {
                drawRect(
                    color = when (c) {
                        AmbientCell.LIMB -> Ink.AmbientLimb
                        AmbientCell.VISOR -> Ink.AmbientVisor
                        AmbientCell.EYE -> Ink.AmbientEye
                        AmbientCell.MARK -> Ink.AmbientMark
                        else -> Ink.AmbientLine
                    },
                    topLeft = Offset((x * cell).toFloat(), (y * cell).toFloat()),
                    size = Size(((end - x) * cell).toFloat(), cell.toFloat()),
                )
            }
            x = end
        }
    }
}

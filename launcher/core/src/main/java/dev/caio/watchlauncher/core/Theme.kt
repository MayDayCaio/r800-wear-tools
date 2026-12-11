package dev.caio.watchlauncher.core

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.roundToInt

/** Colour tokens of the Carta celeste look: ink on true black, one warm accent. */
object LauncherColors {
    /** True black: AMOLED pixels off. The only background. */
    val Black = Color(0xFF000000)
    /** Warm off-white for primary text and lines. */
    val Chalk = Color(0xFFF4F1EA)
    /** Secondary text. */
    val ChalkDim = Color(0xFF9A978F)
    /** Hairlines, rings, dividers and unfilled tracks. */
    val Line = Color(0x3DF4F1EA)
    /** The accent: daylight, selection, "now". */
    val Amber = Color(0xFFFFB21E)
    /** Dark amber for filled shapes behind amber text. */
    val AmberDeep = Color(0xFF2A1600)
    /** Warnings: root open, low battery. */
    val Vermilion = Color(0xFFFF6B3D)
    /** Healthy/connected state: tunnel up, root locked. */
    val Teal = Color(0xFF3FB6A8)
}

/**
 * Type tokens: Radio Canada (humanist sans, variable weight and width) for everything, and
 * Atkinson Hyperlegible Mono where columns must align (the Terminal style, tabular data).
 *
 * Both files are variable fonts. Every weight a style may ask for is declared with its own `wght`
 * setting, so `fontWeight = FontWeight.SemiBold` gives the real cut and never a synthetic bold.
 * Width is an axis of the sans only: ask for it with [sans].
 *
 * Sizes are in sp. On the watch (density 1.875) px = sp x [PX_PER_SP]. Floors: nothing under
 * [MIN_TEXT_SP]; text meant to be read at [READING_TEXT_SP] or more; no weight under 400 except
 * the very large ambient numerals.
 */
@OptIn(ExperimentalTextApi::class) // Font(variationSettings = ...)
object LauncherType {
    /** Pixels per sp on the SM-R800 at font scale 1.0. */
    const val PX_PER_SP = 1.875f
    /** Nothing on screen is smaller than this (22.5 px). Below [READING_TEXT_SP] use weight 600 or more. */
    const val MIN_TEXT_SP = 12f
    /** Text meant to be read aims for this or more (26 px). */
    const val READING_TEXT_SP = 14f

    /** The width axis of Radio Canada: 75 (condensed) to 100 (normal). */
    const val WIDTH_CONDENSED = 75f
    const val WIDTH_NORMAL = 100f

    // Radio Canada stops at 700: a request for 800 or 900 resolves to Bold, without synthetic emboldening.
    private val SANS_WEIGHTS = listOf(FontWeight.Light, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
    // Light is for an ambient clock only: very large numerals, fewer lit pixels per stroke.
    private val MONO_WEIGHTS = listOf(FontWeight.Light, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold)
    private val sansByWidth = ConcurrentHashMap<Int, FontFamily>()

    /**
     * Radio Canada at [width] (clamped to 75..100, whole units), weights Light 300 to Bold 700.
     * Narrow a long Spanish label with this before truncating it. Families are cached.
     */
    fun sans(width: Float = WIDTH_NORMAL): FontFamily {
        val w = width.coerceIn(WIDTH_CONDENSED, WIDTH_NORMAL).roundToInt()
        return sansByWidth.getOrPut(w) {
            FontFamily(
                SANS_WEIGHTS.map {
                    Font(
                        R.font.radio_canada_vf, it,
                        variationSettings = FontVariation.Settings(FontVariation.weight(it.weight), FontVariation.width(w.toFloat())),
                    )
                },
            )
        }
    }

    /** Radio Canada at its normal width (100). */
    val Sans: FontFamily = sans(WIDTH_NORMAL)

    /** Radio Canada at its narrowest (75): about a quarter more characters per line. */
    val SansCondensed: FontFamily = sans(WIDTH_CONDENSED)

    /** Atkinson Hyperlegible Mono, Light 300 to ExtraBold 800 (Light: ambient numerals only). Slashed zero; keep it to mono contexts. */
    val Mono: FontFamily = FontFamily(
        MONO_WEIGHTS.map {
            Font(R.font.atkinson_hyperlegible_mono_vf, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
        },
    )

    /**
     * Lining figures of equal width, for a clock or a column that must not shift when a digit
     * changes. Both faces already draw them by default; setting it keeps that explicit.
     */
    const val TABULAR_FIGURES = "tnum, lnum"

    /** This style with tabular lining figures. */
    fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = TABULAR_FIGURES)

    /**
     * The accent voice: what an italic line used to say. There is no italic in this system (a sans
     * italic at 15 sp reads worse than the upright): the line keeps its role through weight and colour.
     */
    fun TextStyle.accent(color: Color = LauncherColors.Amber): TextStyle = copy(fontWeight = FontWeight.SemiBold, color = color)

    /** The clock, alone on its screen: 60 sp (112.5 px). */
    val Time = TextStyle(
        fontFamily = sans(88f), fontWeight = FontWeight.SemiBold,
        fontSize = 60.sp, lineHeight = 54.sp, letterSpacing = (-0.01).em, fontFeatureSettings = TABULAR_FIGURES,
    )
    /** The ambient clock: same size and place as [Time], only lighter. The one use of weight 300. */
    val TimeAmbient = Time.copy(fontWeight = FontWeight.Light)
    /** The clock when it shares a card with other content: 44 sp (82.5 px). */
    val TimeSmall = TextStyle(
        fontFamily = sans(92f), fontWeight = FontWeight.SemiBold,
        fontSize = 44.sp, lineHeight = 40.sp, letterSpacing = (-0.005).em, fontFeatureSettings = TABULAR_FIGURES,
    )
    /** The clock of a mono style: 30 sp (56.25 px). */
    val TimeMono = TextStyle(
        fontFamily = Mono, fontWeight = FontWeight.Bold,
        fontSize = 30.sp, lineHeight = 30.sp, letterSpacing = (-0.01).em, fontFeatureSettings = TABULAR_FIGURES,
    )
    /** The one thing that matters now: an event title, the focused app, a style name. 18 sp (33.75 px). */
    val Title = TextStyle(fontFamily = sans(84f), fontWeight = FontWeight.SemiBold, fontSize = 18.sp, lineHeight = 20.sp)
    /** Words that go with a figure, list rows: 15 sp (28 px). */
    val Body = TextStyle(
        fontFamily = sans(90f), fontWeight = FontWeight.Medium,
        fontSize = 15.sp, lineHeight = 17.sp, letterSpacing = 0.005.em,
    )
    /** Figures: "17:30", "9°", "62 %", "4.812". 15 sp (28 px), tabular. */
    val Data = TextStyle(
        fontFamily = sans(95f), fontWeight = FontWeight.SemiBold,
        fontSize = 15.sp, lineHeight = 17.sp, fontFeatureSettings = TABULAR_FIGURES,
    )
    /** Rows of a mono style: 14 sp (26.25 px). Use Bold for emphasis. */
    val DataMono = TextStyle(
        fontFamily = Mono, fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp, lineHeight = 19.sp, fontFeatureSettings = TABULAR_FIGURES,
    )
    /** Short header labels: "vie 11 dic", "62 %". 13 sp (24.4 px), never lighter than 600. */
    val Label = TextStyle(
        fontFamily = sans(92f), fontWeight = FontWeight.SemiBold,
        fontSize = 13.sp, lineHeight = 15.sp, letterSpacing = 0.015.em, fontFeatureSettings = TABULAR_FIGURES,
    )

    /** Every role above, by name: for tests and specimens. */
    val roles: Map<String, TextStyle> = mapOf(
        "Time" to Time, "TimeAmbient" to TimeAmbient, "TimeSmall" to TimeSmall, "TimeMono" to TimeMono,
        "Title" to Title, "Body" to Body, "Data" to Data, "DataMono" to DataMono, "Label" to Label,
    )

    /**
     * Parses both font files so the first text of the first frame finds them in the system's
     * typeface cache. Call it from a background thread at start-up; failures are ignored (the
     * text then loads the font itself, as before).
     */
    fun warmUp(context: Context) {
        runCatching {
            context.resources.getFont(R.font.radio_canada_vf)
            context.resources.getFont(R.font.atkinson_hyperlegible_mono_vf)
        }
    }
}

/** Thin strokes of the look, in dp. */
object LauncherStroke {
    val Hairline = 1.dp
    val Line = 1.5.dp
    val Accent = 3.dp
}

/** Wear Material 3 themed with the launcher tokens. The app applies it around every style. */
@Composable
fun LauncherTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = ColorScheme(
            primary = LauncherColors.Amber,
            onPrimary = LauncherColors.Black,
            primaryContainer = LauncherColors.AmberDeep,
            onPrimaryContainer = LauncherColors.Amber,
            background = LauncherColors.Black,
            onBackground = LauncherColors.Chalk,
            onSurface = LauncherColors.Chalk,
            onSurfaceVariant = LauncherColors.ChalkDim,
            outline = LauncherColors.Line,
            error = LauncherColors.Vermilion,
        ),
        content = content,
    )
}

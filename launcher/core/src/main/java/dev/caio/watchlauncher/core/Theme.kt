package dev.caio.watchlauncher.core

import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme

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
 * Type tokens: Cormorant (serif, italic for display) and JetBrains Mono. Sizes in sp, so the font scale applies.
 *
 * Both files are variable fonts, and Cormorant's default instance is Light (300): every weight a
 * style may ask for is declared here with its own `wght` setting, so `fontWeight = FontWeight.Medium`
 * gives the real Medium cut instead of a synthetic bold over Light.
 */
@OptIn(ExperimentalTextApi::class) // Font(variationSettings = ...)
object LauncherType {
    private fun weight(value: Int) = FontVariation.Settings(FontVariation.weight(value))
    private val SERIF_WEIGHTS = listOf(FontWeight.Light, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
    private val MONO_WEIGHTS = listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold)

    /** Cormorant, Light (300) to Bold (700), upright and italic. */
    val Serif = FontFamily(
        SERIF_WEIGHTS.map { Font(R.font.cormorant, it, FontStyle.Normal, variationSettings = weight(it.weight)) } +
            SERIF_WEIGHTS.map { Font(R.font.cormorant_italic, it, FontStyle.Italic, variationSettings = weight(it.weight)) },
    )

    /** JetBrains Mono, Normal (400), Medium (500) and SemiBold (600). */
    val Mono = FontFamily(MONO_WEIGHTS.map { Font(R.font.jetbrains_mono, it, variationSettings = weight(it.weight)) })

    /**
     * Cormorant draws old-style figures by default: 3, 4, 5, 7 and 9 hang below the baseline (and
     * "11" reads as "II"). Set this as `fontFeatureSettings` on every serif text that shows digits.
     */
    const val LINING_FIGURES = "lnum"

    /** Lining figures of equal width, for a clock that must not shift when the minute changes. */
    const val TABULAR_FIGURES = "lnum, tnum"

    /** The clock. */
    val Display = TextStyle(
        fontFamily = Serif, fontStyle = FontStyle.Italic, fontWeight = FontWeight.Medium,
        fontSize = 56.sp, lineHeight = 56.sp, fontFeatureSettings = TABULAR_FIGURES,
    )
    /** An event title, a card heading, a style name. */
    val Title = TextStyle(
        fontFamily = Serif, fontStyle = FontStyle.Italic, fontWeight = FontWeight.Medium,
        fontSize = 22.sp, lineHeight = 24.sp, fontFeatureSettings = LINING_FIGURES,
    )
    /** Running text. */
    val Body = TextStyle(fontFamily = Serif, fontSize = 17.sp, lineHeight = 20.sp, fontFeatureSettings = LINING_FIGURES)
    /** Figures and data rows: "17:30 · en 50 min". */
    val Data = TextStyle(fontFamily = Mono, fontSize = 13.sp, lineHeight = 16.sp)
    /** Small caps-like labels: "VIE 11 DIC". Write the text in upper case. */
    val Label = TextStyle(fontFamily = Mono, fontSize = 10.sp, lineHeight = 12.sp, letterSpacing = 1.5.sp)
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

package dev.caio.watchlauncher.style.atlas

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import dev.caio.watchlauncher.core.LauncherType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The legibility floors of the leaves' type, on the watch's own geometry (one design unit = one pixel). */
class AtlasTypeTest {
    private val watch = AtlasMetrics(unit = (192f / 360f).dp, fontScale = 1f)
    private val type = AtlasType(watch)

    private val read: Map<String, TextStyle> = mapOf(
        "heading" to type.heading, "title" to type.title, "body" to type.body, "stat" to type.stat,
        "rowTime" to type.rowTime, "rowTitle" to type.rowTitle, "small" to type.small, "aside" to type.aside,
        "key" to type.key, "value" to type.value, "hero" to type.hero, "app" to type.app, "tech" to type.tech,
    )

    private fun TextStyle.px(): Float = fontSize.value * LauncherType.PX_PER_SP

    @Test fun nothingReadIsUnderTwelveSp() {
        read.forEach { (name, style) -> assertTrue("$name is ${style.fontSize.value} sp", style.fontSize.value >= LauncherType.MIN_TEXT_SP - 0.001f) }
        assertEquals(LauncherType.MIN_TEXT_SP * LauncherType.PX_PER_SP, TEXT_FLOOR, 0.001f)
    }

    @Test fun theAppNamesOfTheBlockSitOnTheFloorAndAreSemibold() {
        // Two names share the 223 px of a leaf: "Cronómetro" is still whole at the floor, with about a pixel to spare.
        assertEquals(TEXT_FLOOR, type.cell.px(), 0.01f)
        assertEquals(FontWeight.SemiBold, type.cell.fontWeight)
    }

    @Test fun noWeightUnderMediumAndTheClockIsSemibold() {
        (read + ("cell" to type.cell)).forEach { (name, style) ->
            assertTrue("$name is ${style.fontWeight}", style.fontWeight!!.weight >= FontWeight.Medium.weight)
        }
        assertEquals(FontWeight.SemiBold, type.time.fontWeight)
    }

    @Test fun figuresAreTabularEverywhere() {
        (read.values + type.cell + type.time).forEach { assertEquals(LauncherType.TABULAR_FIGURES, it.fontFeatureSettings) }
    }

    @Test fun theClockKeepsItsSize() {
        assertEquals(64f, type.time.px(), 0.01f)
        assertEquals(52f, AtlasType(AtlasMetrics(watch.unit, 1.3f)).time.px() * 1.3f, 0.01f)
    }
}

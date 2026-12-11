package dev.caio.watchlauncher.style.tarjetas

import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import dev.caio.watchlauncher.core.LauncherType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The legibility rules of the style's type. One design pixel is one watch pixel: 22.5 px is 12 sp. */
class TarjetasTypeTest {
    private val type = TarjetasType(1f)

    private val styles: Map<String, TextStyle> = with(type) {
        mapOf(
            "note" to note, "noteLarge" to noteLarge, "label" to label, "labelLarge" to labelLarge, "header" to header, "row" to row, "rowTight" to rowTight, "detail" to detail,
            "clock" to clock, "chip" to chip, "degrees" to degrees, "battery" to battery, "percent" to percent, "steps" to steps,
            "title" to title, "titleSmall" to titleSmall, "weatherRow" to weatherRow, "appName" to appName,
            "appNameSmall" to appNameSmall, "initial" to initial, "ambientClock" to ambientClock,
        ) + (eventOneLineOnly + eventTwoLines + conditionSizes + appNameTwo + ambientEventSizes + noteRoomySizes + peekSizes).mapIndexed { i, style -> "step$i" to style }
    }

    @Test
    fun `text under 12 sp is semibold or heavier`() {
        val minPx = LauncherType.MIN_TEXT_SP * LauncherType.PX_PER_SP
        styles.filterValues { it.fontSize.value < minPx }.forEach { (name, style) ->
            assertTrue("$name is ${style.fontSize.value} px at ${style.fontWeight}", style.fontWeight!!.weight >= FontWeight.SemiBold.weight)
        }
    }

    @Test
    fun `only the always-on clock is lighter than medium`() {
        val light = styles.filterValues { it.fontWeight!!.weight < FontWeight.Medium.weight }.keys
        assertEquals(setOf("ambientClock"), light)
    }

    @Test
    fun `every figure is tabular and lining`() {
        styles.forEach { (name, style) -> assertEquals(name, LauncherType.TABULAR_FIGURES, style.fontFeatureSettings) }
    }

    @Test
    fun `the font scale reaches every size in a straight line`() {
        val large = TarjetasType(1.15f)
        assertEquals(type.clock.fontSize.value * 1.15f, large.clock.fontSize.value, 0.01f)
        assertEquals(type.note.fontSize.value * 1.15f, large.note.fontSize.value, 0.01f)
        // The one exception: over the clock of the first card the header keeps its size.
        assertEquals(type.header.fontSize.value, large.header.fontSize.value, 0.75f)
    }

    @Test
    fun `the lines read alone are at reading size`() {
        val minPx = LauncherType.MIN_TEXT_SP * LauncherType.PX_PER_SP
        with(type) {
            listOf(labelLarge, detail, title, noteRoomySizes.first(), peekSizes.first(), ambientEvent).forEach {
                assertTrue("${it.fontSize.value} px", it.fontSize.value >= minPx)
            }
            // Always-on never steps down a size: it narrows, then it is cut.
            ambientEventSizes.forEach { assertTrue("${it.fontSize.value} px", it.fontSize.value >= minPx) }
        }
    }

    @Test
    fun `no fallback goes under 18 px`() {
        with(type) {
            (conditionSizes + noteSizes + noteRoomySizes + peekSizes + listOf(rowTight, narrow(rowTight))).forEach {
                assertTrue("${it.fontSize.value} px", it.fontSize.value >= 18f)
            }
        }
    }

    @Test
    fun `the lines raised to reading size do not grow past what the large scale held`() {
        val large = TarjetasType(1.15f)
        assertEquals(20f * 1.15f, large.labelLarge.fontSize.value, 0.01f)
        assertEquals(22f * 1.15f, large.detail.fontSize.value, 0.01f)
        assertEquals(22f * 1.15f, large.title.fontSize.value, 0.01f)
        assertEquals(20f, large.rowTight.fontSize.value, 0.01f)
        assertEquals(type.labelLarge.lineHeight.value, type.label.lineHeight.value)
    }

    @Test
    fun `no line of the layout changed height with the typeface`() {
        // The line heights the layout was drawn with: a size may grow, its line box may not.
        assertEquals(17f, type.note.lineHeight.value)
        assertEquals(17f, type.noteLarge.lineHeight.value)
        assertEquals(18f, type.label.lineHeight.value)
        assertEquals(18f, type.row.lineHeight.value)
        assertEquals(19f, type.detail.lineHeight.value)
        assertEquals(58f, type.clock.lineHeight.value)
        assertEquals(26f, type.event.lineHeight.value)
        assertEquals(24f, type.title.lineHeight.value)
        assertEquals(68f, type.ambientClock.lineHeight.value)
    }
}

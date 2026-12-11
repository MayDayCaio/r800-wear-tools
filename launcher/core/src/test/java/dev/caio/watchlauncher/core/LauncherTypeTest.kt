package dev.caio.watchlauncher.core

import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pins the legibility floors of the core type roles: the watch is read at a glance, 1 sp = 1.875 px. */
class LauncherTypeTest {
    private fun sp(role: String) = LauncherType.roles.getValue(role).fontSize.value

    @Test fun noRoleIsSmallerThanTheFloor() {
        LauncherType.roles.forEach { (name, style) ->
            assertTrue("$name is ${style.fontSize}", style.fontSize.isSp && style.fontSize.value >= LauncherType.MIN_TEXT_SP)
        }
        assertEquals(12f, LauncherType.MIN_TEXT_SP, 0f)
    }

    @Test fun textMeantToBeReadIsFourteenSpOrMore() {
        assertEquals(14f, LauncherType.READING_TEXT_SP, 0f)
        listOf("Title", "Body", "Data", "DataMono").forEach { assertTrue("$it is ${sp(it)} sp", sp(it) >= LauncherType.READING_TEXT_SP) }
    }

    @Test fun rolesKeepTheirSizes() {
        val expected = mapOf(
            "Time" to 60f, "TimeAmbient" to 60f, "TimeSmall" to 44f, "TimeMono" to 30f,
            "Title" to 18f, "Body" to 15f, "Data" to 15f, "DataMono" to 14f, "Label" to 13f,
        )
        assertEquals(expected, LauncherType.roles.mapValues { it.value.fontSize.value })
    }

    @Test fun onlyTheAmbientClockIsLighterThanRegular() {
        LauncherType.roles.forEach { (name, style) ->
            val weight = style.fontWeight ?: FontWeight.Normal
            if (name == "TimeAmbient") assertEquals(FontWeight.Light, weight)
            else assertTrue("$name is $weight", weight.weight >= 400)
        }
    }

    @Test fun textUnderTheReadingSizeIsSemiBoldOrHeavier() {
        LauncherType.roles.filterValues { it.fontSize.value < LauncherType.READING_TEXT_SP }.forEach { (name, style) ->
            assertTrue("$name is ${style.fontWeight}", (style.fontWeight?.weight ?: 400) >= 600)
        }
    }

    @Test fun clocksAndFiguresAreTabular() {
        listOf("Time", "TimeAmbient", "TimeSmall", "TimeMono", "Data", "DataMono", "Label").forEach {
            assertEquals(it, LauncherType.TABULAR_FIGURES, LauncherType.roles.getValue(it).fontFeatureSettings)
        }
        with(LauncherType) { assertEquals(TABULAR_FIGURES, Body.tabular().fontFeatureSettings) }
    }

    @Test fun theAmbientClockOnlyChangesWeight() {
        assertEquals(LauncherType.Time, LauncherType.TimeAmbient.copy(fontWeight = LauncherType.Time.fontWeight))
    }

    @Test fun widthIsClampedToTheAxisAndFamiliesAreCached() {
        assertSame(LauncherType.Sans, LauncherType.sans(100f))
        assertSame(LauncherType.Sans, LauncherType.sans(140f))
        assertSame(LauncherType.SansCondensed, LauncherType.sans(10f))
        assertSame(LauncherType.sans(84f), LauncherType.sans(84.2f))
        assertNotSame(LauncherType.Sans, LauncherType.SansCondensed)
    }

    @Test fun theAccentIsWeightAndColourNotItalic() {
        val accent = with(LauncherType) { Body.accent() }
        assertEquals(FontWeight.SemiBold, accent.fontWeight)
        assertEquals(LauncherColors.Amber, accent.color)
        assertEquals(null, accent.fontStyle)
        assertEquals(LauncherType.Body.fontSize, accent.fontSize)
    }
}

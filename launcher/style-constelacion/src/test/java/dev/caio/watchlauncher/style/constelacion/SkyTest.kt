package dev.caio.watchlauncher.style.constelacion

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.SampleData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot

class SkyTest {
    private fun app(label: String, pkg: String = "org.example.${label.lowercase()}", count: Int = 0) =
        AppInfo(label, pkg, "Main", count)

    private fun thirtyApps() = (1..30).map { app("Aplicación número $it", "org.example.app$it", count = it % 7) }

    @Test fun appsAreSortedIntoTheFourConstellationsOfTheMockup() {
        assertEquals(Constellation.DIA, constellationOf(app("Agenda", "com.google.android.calendar")))
        assertEquals(Constellation.DIA, constellationOf(app("Alarma", "com.google.android.deskclock")))
        assertEquals(Constellation.FUERA, constellationOf(app("Tiempo", "com.google.android.apps.weather")))
        assertEquals(Constellation.FUERA, constellationOf(app("Mapas", "com.google.android.apps.maps")))
        assertEquals(Constellation.TALLER, constellationOf(app("Tailscale", "com.tailscale.ipn")))
        assertEquals(Constellation.TALLER, constellationOf(app("Root", "dev.caio.rootctl")))
        assertEquals(Constellation.SISTEMA, constellationOf(app("Ajustes", "com.android.settings")))
        assertEquals(Constellation.SISTEMA, constellationOf(app("Play Store", "com.android.vending")))
        assertEquals(Constellation.SISTEMA, constellationOf(app("Algo desconocido")))
    }

    @Test fun rolesDecideWhichLiveDatumAStarShows() {
        assertEquals(AppRole.CALENDAR, roleOf(app("Agenda", "com.google.android.calendar")))
        assertEquals(AppRole.CLOCK, roleOf(app("Cronómetro", "com.google.android.deskclock")))
        assertEquals(AppRole.WEATHER, roleOf(app("Tiempo", "com.google.android.apps.weather")))
        assertEquals(AppRole.TAILSCALE, roleOf(app("Tailscale", "com.tailscale.ipn")))
        assertEquals(AppRole.ROOT, roleOf(app("Root", "dev.caio.rootctl")))
        assertEquals(AppRole.SETTINGS, roleOf(app("Ajustes", "com.android.settings")))
        assertEquals(AppRole.OTHER, roleOf(app("Play Store", "com.android.vending")))
    }

    @Test fun everyAppIsAStarAndTheSwitcherIsTheLastOne() {
        val sky = buildSky(SampleData.apps, "Estilos")
        assertEquals(SampleData.apps.size + 1, sky.stars.size)
        assertEquals(SampleData.apps.map { it.key }.toSet(), sky.stars.mapNotNull { it.app?.key }.toSet())
        val last = sky.stars.last()
        assertNull(last.app)
        assertEquals(SWITCHER_KEY, last.key)
        assertEquals("Estilos", last.label)
        assertEquals(Constellation.SISTEMA, last.constellation)
    }

    @Test fun withNoAppsTheSkyStillOffersTheSwitcher() {
        val sky = buildSky(emptyList(), "Estilos")
        assertEquals(1, sky.stars.size)
        assertEquals(SWITCHER_KEY, sky.stars[0].key)
        assertEquals(0f, sky.rotationFor(0), 0.001f)
    }

    @Test fun theMoreAnAppIsUsedTheBrighterAndNearerThePole() {
        val sky = buildSky(SampleData.apps, "Estilos")
        val tailscale = sky.stars.first { it.label == "Tailscale" }   // 9 launches, the most used
        val settings = sky.stars.first { it.label == "Ajustes" }      // 3 launches
        val maps = sky.stars.first { it.label == "Mapas" }            // never launched
        assertEquals(Sky.RADIUS_MIN, tailscale.radius, 0.001f)
        assertEquals(Sky.SIZE_MAX, tailscale.size, 0.001f)
        assertTrue(tailscale.radius < settings.radius && settings.radius < maps.radius)
        assertTrue(tailscale.size > settings.size && settings.size > maps.size)
        assertEquals(Sky.SIZE_MIN, maps.size, 0.001f)
        assertTrue(sky.stars.all { it.radius in Sky.RADIUS_MIN..Sky.RADIUS_MAX })
    }

    @Test fun whenNothingWasEverLaunchedNoStarIsBright() {
        val sky = buildSky(listOf(app("Uno"), app("Dos")), "Estilos")
        assertTrue(sky.stars.all { it.brightness == 0f && it.size == Sky.SIZE_MIN })
    }

    @Test fun starsOfAConstellationAreContiguousAndStepIsOnePerStar() {
        val sky = buildSky(SampleData.apps, "Estilos")
        val groups = sky.stars.map { it.constellation }
        assertEquals(groups.distinct().size, groups.zipWithNext().count { (a, b) -> a != b } + 1)
        // Inside a constellation two neighbours are exactly one step apart; the next star is counter-clockwise.
        sky.stars.zipWithNext().filter { (a, b) -> a.constellation == b.constellation }.forEach { (a, b) ->
            assertEquals(sky.step, a.angle - b.angle, 0.001f)
        }
        assertTrue(sky.step <= Sky.MAX_STEP)
    }

    @Test fun thirtyAppsFitInOneTurnWithoutSharingAnAngle() {
        val sky = buildSky(thirtyApps(), "Estilos")
        assertEquals(31, sky.stars.size)
        assertTrue(sky.stars.last().angle > -360f)
        sky.stars.zipWithNext().forEach { (a, b) -> assertTrue(a.angle - b.angle >= sky.step - 0.001f) }
        // Neighbours never sit on top of each other.
        val rot = 0f
        sky.stars.zipWithNext().forEach { (a, b) ->
            val d = hypot(
                SkyGeometry.starX(a.radius, a.angle + rot) - SkyGeometry.starX(b.radius, b.angle + rot),
                SkyGeometry.starY(a.radius, a.angle + rot) - SkyGeometry.starY(b.radius, b.angle + rot),
            )
            assertTrue("stars ${a.label} and ${b.label} are $d apart", d >= 12f)
        }
    }

    @Test fun theSelectedStarSitsOnTheMeridian() {
        val sky = buildSky(SampleData.apps, "Estilos")
        sky.stars.forEachIndexed { i, star ->
            val rot = sky.rotationFor(i)
            assertEquals(SkyGeometry.POLE_X, SkyGeometry.starX(star.radius, star.angle + rot), 0.01f)
            assertEquals(SkyGeometry.POLE_Y - star.radius, SkyGeometry.starY(star.radius, star.angle + rot), 0.01f)
        }
    }

    @Test fun bezelStepsGoRoundThroughHome() {
        assertEquals(0, stepSelection(count = 3, current = null, step = 1))       // home -> first star
        assertEquals(2, stepSelection(count = 3, current = null, step = -1))      // home -> last star (switcher)
        assertEquals(1, stepSelection(count = 3, current = 0, step = 1))
        assertNull(stepSelection(count = 3, current = 2, step = 1))               // past the last star -> home
        assertNull(stepSelection(count = 3, current = 0, step = -1))
        assertEquals(1, stepSelection(count = 3, current = null, step = 2))
        assertEquals(1, stepSelection(count = 3, current = 1, step = 0))
        assertNull(stepSelection(count = 0, current = null, step = 1))
        assertEquals(0, stepSelection(count = 3, current = 7, step = 1))          // a stale index counts as home
    }

    @Test fun indexOfKeyFindsAStarOrSaysHome() {
        val sky = buildSky(SampleData.apps, "Estilos")
        assertEquals(sky.stars.size - 1, sky.indexOf(SWITCHER_KEY))
        assertEquals(-1, sky.indexOf(null))
        assertEquals(-1, sky.indexOf("gone/App"))
    }

    @Test fun theSkyTurnsTheShortWay() {
        assertEquals(30f, shortestTurn(0f, 30f), 0.001f)
        assertEquals(-30f, shortestTurn(30f, 0f), 0.001f)
        assertEquals(20f, shortestTurn(350f, 10f), 0.001f)
        assertEquals(-20f, shortestTurn(10f, 350f), 0.001f)
        assertEquals(20f, shortestTurn(710f, 10f), 0.001f)
        assertEquals(0f, shortestTurn(-360f, 0f), 0.001f)
    }

    @Test fun horizonDipsAtTheEdgesLikeTheMockup() {
        assertEquals(246f, SkyGeometry.horizonY(0f), 0.001f)
        assertEquals(239f, SkyGeometry.horizonY(180f), 0.001f)
        assertEquals(246f, SkyGeometry.horizonY(360f), 0.001f)
    }

    @Test fun aTapPicksTheNearestVisibleStarWithinReach() {
        val xs = floatArrayOf(100f, 130f, 180f)
        val ys = floatArrayOf(100f, 100f, 300f)   // the third one is below the horizon
        assertEquals(0, nearestStar(xs, ys, 3, 104f, 98f, 30f))
        assertEquals(1, nearestStar(xs, ys, 3, 120f, 100f, 30f))
        assertEquals(-1, nearestStar(xs, ys, 3, 20f, 20f, 30f))
        assertEquals(-1, nearestStar(xs, ys, 3, 180f, 300f, 30f))
        assertEquals(-1, nearestStar(xs, ys, 0, 100f, 100f, 30f))
    }

    @Test fun longLabelsAreCutWithAnEllipsis() {
        assertEquals("Mapas", skyLabel("Mapas"))
        assertEquals("Cronómetro", skyLabel("Cronómetro"))
        assertEquals("Aplicación…", skyLabel("Aplicación número 12"))
        assertTrue(skyLabel("Supercalifragilisticoespialidoso").length <= Sky.LABEL_MAX_CHARS)
    }

    @Test fun labelsNeverOverlapEachOtherTheReticleOrTheHorizon() {
        val sky = buildSky(thirtyApps(), "Estilos")
        val widths = FloatArray(sky.stars.size) { 70f }
        val height = 15f
        for (selected in sky.stars.indices) {
            val plan = placeLabels(sky, selected, widths, height)
            assertTrue("the selected star is named under the horizon, not in the sky", plan.dx[selected].isNaN())
            val rot = sky.rotationFor(selected)
            val rects = sky.stars.indices.filter { !plan.dx[it].isNaN() }.map { i ->
                val x = SkyGeometry.starX(sky.stars[i].radius, sky.stars[i].angle + rot) + plan.dx[i]
                val y = SkyGeometry.starY(sky.stars[i].radius, sky.stars[i].angle + rot) + plan.dy[i]
                floatArrayOf(x, y, x + widths[i], y + height)
            }
            assertTrue(rects.size <= Sky.MAX_LABELS)
            val sx = SkyGeometry.POLE_X
            val sy = SkyGeometry.POLE_Y - sky.stars[selected].radius
            rects.forEachIndexed { a, r ->
                assertTrue("label under the horizon", r[3] <= SkyGeometry.horizonY(180f))
                assertTrue("label off the round screen", hypot(r[0] - 180f, r[1] - 180f) <= 180f && hypot(r[2] - 180f, r[1] - 180f) <= 180f)
                val hitsReticle = r[0] < sx + Sky.RETICLE && r[2] > sx - Sky.RETICLE && r[1] < sy + Sky.RETICLE && r[3] > sy - Sky.RETICLE
                assertFalse("label over the reticle", hitsReticle)
                rects.drop(a + 1).forEach { o ->
                    assertFalse("two labels overlap", r[0] < o[2] && r[2] > o[0] && r[1] < o[3] && r[3] > o[1])
                }
            }
        }
    }

    @Test fun inASmallSkyTheNeighboursOfTheSelectedConstellationAreNamed() {
        val sky = buildSky(SampleData.apps, "Estilos")
        val selected = sky.stars.indexOfFirst { it.label == "Alarma" }
        val plan = placeLabels(sky, selected, FloatArray(sky.stars.size) { 60f }, 15f)
        val chrono = sky.stars.indexOfFirst { it.label == "Cronómetro" }
        assertFalse(plan.dx[chrono].isNaN())
        assertTrue(abs(plan.dx[chrono]) < 100f)
    }
}

package dev.caio.watchlauncher.style.dial

import dev.caio.watchlauncher.core.AppInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DialGlyphsTest {
    private fun app(label: String, pkg: String = "com.example.app", activity: String = "Main") = AppInfo(label, pkg, activity)

    @Test fun appsWithLiveDataGetTheGlyphOfTheirDatum() {
        assertEquals(DialIcon.WEATHER, dialIcon(app("Tiempo", "com.google.android.wearable.weather")))
        assertEquals(DialIcon.CALENDAR, dialIcon(app("Agenda", "com.google.android.calendar")))
        assertEquals(DialIcon.TAILSCALE, dialIcon(app("Tailscale", "com.tailscale.ipn")))
        assertEquals(DialIcon.ROOT, dialIcon(app("rootctl", "dev.caio.rootctl")))
        assertEquals(DialIcon.SETTINGS, dialIcon(app("Ajustes", "com.android.settings")))
        assertEquals(DialIcon.CLAUDE, dialIcon(app("Claude", "dev.caio.claudewatch")))
        assertEquals(DialIcon.HEALTH, dialIcon(app("Fit", "com.google.android.apps.fitness")))
    }

    @Test fun usualWatchAppsAreRecognisedByTheirSpanishLabel() {
        assertEquals(DialIcon.MAPS, dialIcon(app("Mapas", "com.google.android.apps.maps")))
        assertEquals(DialIcon.PHONE, dialIcon(app("Teléfono", "com.google.android.dialer")))
        assertEquals(DialIcon.CONTACTS, dialIcon(app("Contactos")))
        assertEquals(DialIcon.MESSAGES, dialIcon(app("Mensajes")))
        assertEquals(DialIcon.STORE, dialIcon(app("Play Store", "com.android.vending")))
        assertEquals(DialIcon.NOTES, dialIcon(app("Recordatorios y notas de voz")))
        assertEquals(DialIcon.MUSIC, dialIcon(app("Música")))
    }

    @Test fun theClockAppsSharingOnePackageAreToldApart() {
        val pkg = "com.google.android.deskclock"
        assertEquals(DialIcon.ALARM, dialIcon(app("Alarma", pkg, "AlarmActivity")))
        assertEquals(DialIcon.STOPWATCH, dialIcon(app("Cronómetro", pkg, "StopwatchActivity")))
        assertEquals(DialIcon.TIMER, dialIcon(app("Temporizador", pkg, "TimerActivity")))
        assertEquals(DialIcon.CLOCK, dialIcon(app("Reloj", pkg, "Main")))
    }

    @Test fun lookAlikeNamesDoNotGetTheWrongGlyph() {
        assertEquals(DialIcon.SEARCH, dialIcon(app("Buscar mi teléfono")))
        // Play services is not the mail app, and laps are not the weather.
        assertNull(dialIcon(app("Servicios de Google Play", "com.google.android.gms")))
        assertNull(dialIcon(app("Tiempos de vuelta", "com.example.laps")))
    }

    @Test fun theRecorderAndTheAssistantAreToldApart() {
        assertEquals(DialIcon.RECORDER, dialIcon(app("Grabadora")))
        assertEquals(DialIcon.MICROPHONE, dialIcon(app("Asistente")))
    }

    @Test fun aGlyphAppearsOnceOnTheRingAndTheSecondAppShowsItsMonogram() {
        val slots = buildSlots(
            listOf(
                AppInfo("Tiempo", "com.google.android.wearable.weather", "Main", launchCount = 9),
                AppInfo("El tiempo", "es.aemet.app", "Main", launchCount = 3),
                AppInfo("Traductor", "com.example.translate", "Main", launchCount = 1),
            ),
        )
        assertEquals(listOf(DialIcon.TODAY, DialIcon.WEATHER, null, null, DialIcon.STYLES), slotIcons(slots))
    }

    @Test fun theMonogramIsTheFirstLetterOrDigitInUpperCase() {
        assertEquals("L", monogram("Lavado de manos"))
        assertEquals("R", monogram("rootctl"))
        assertEquals("Á", monogram("álbum"))
        assertEquals("3", monogram("3D Viewer"))
        assertEquals("M", monogram("¡Música!"))
        assertEquals("·", monogram(""))
    }

    @Test fun anUnknownAppGetsNoGlyph() {
        assertNull(dialIcon(app("Lavado de manos", "com.google.android.wearable.handwash")))
        assertNull(dialIcon(app("Traductor", "com.example.translate")))
    }

    @Test fun everyGlyphHasSomethingToDraw() {
        for (icon in DialIcon.entries) {
            val data = icon.data
            assertTrue(icon.name, data.stroke.startsWith("M") || data.fill.startsWith("M"))
        }
    }
}

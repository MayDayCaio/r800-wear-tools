package dev.caio.watchlauncher.style.constelacion

import dev.caio.watchlauncher.core.AppInfo

/** App lists for the screenshots and the layout tests. Invented, test only. */
internal object ScreenshotData {
    /** What the watch really has, more or less: 13 apps with uneven use. */
    val WATCH_APPS: List<AppInfo> = listOf(
        AppInfo("Agenda", "com.google.android.calendar", "Main", 14),
        AppInfo("Alarma", "com.google.android.deskclock", "Alarm", 6),
        AppInfo("Cronómetro", "com.google.android.deskclock", "Stopwatch", 2),
        AppInfo("Tiempo", "com.google.android.apps.weather", "Main", 9),
        AppInfo("Mapas", "com.google.android.apps.maps", "Main", 1),
        AppInfo("Fit", "com.google.android.apps.fitness", "Main", 3),
        AppInfo("Claude", "dev.caio.claudewatch", "Main", 11),
        AppInfo("Tailscale", "com.tailscale.ipn", "Main", 7),
        AppInfo("Root", "dev.caio.rootctl", "Main", 2),
        AppInfo("Ajustes", "com.android.settings", "Main", 5),
        AppInfo("Play Store", "com.android.vending", "Main", 1),
        AppInfo("Contactos", "com.google.android.contacts", "Main", 0),
        AppInfo("Teléfono", "com.google.android.dialer", "Main", 0),
    )

    val THIRTY_APPS: List<AppInfo> = WATCH_APPS + listOf(
        AppInfo("Mensajes", "com.google.android.apps.messaging", "Main", 4),
        AppInfo("Keep", "com.google.android.keep", "Main", 3),
        AppInfo("Recordatorios", "com.example.reminders", "Main", 0),
        AppInfo("Temporizador", "com.google.android.deskclock", "Timer", 1),
        AppInfo("Spotify", "com.spotify.music", "Main", 8),
        AppInfo("Wallet", "com.google.android.apps.walletnfcrel", "Main", 2),
        AppInfo("Brújula", "com.example.compass", "Main", 0),
        AppInfo("Traductor", "com.google.android.apps.translate", "Main", 0),
        AppInfo("YouTube Music", "com.google.android.apps.youtube.music", "Main", 1),
        AppInfo("Termux", "com.termux", "Main", 5),
        AppInfo("GitHub", "com.github.android", "Main", 0),
        AppInfo("Linterna", "com.example.flashlight", "Main", 2),
        AppInfo("Calculadora", "com.google.android.calculator", "Main", 1),
        AppInfo("Grabadora", "com.google.android.apps.recorder", "Main", 0),
        AppInfo("Galería", "com.example.gallery", "Main", 0),
        AppInfo("Buscar mi móvil", "com.example.findphone", "Main", 0),
        AppInfo("Respiración", "com.example.breathe", "Main", 0),
    )
}

package dev.caio.watchlauncher.style.dial

import dev.caio.watchlauncher.core.AppInfo

/*
 * The dial's own icons. The mockup draws every app as a thin line glyph, so the ring reads as one
 * engraved instrument instead of a row of unrelated stickers. Apps the dial recognises get a glyph;
 * every other app gets a monogram in the same line: its initial in a circle. No launcher icon is
 * ever loaded: nothing coloured competes with the amber of the selection, and nothing is decoded
 * at start-up.
 *
 * Glyphs are SVG path data in the mockup's box: about 18 units across, centred on (0, 0),
 * meant for a 1.5 unit round stroke.
 */

/**
 * Path data of one glyph: [stroke] is outlined, [fill] is filled (dots), [teeth] is the dashed
 * thick circle that makes the cog of the settings glyph.
 */
data class GlyphData(val stroke: String, val fill: String = "", val teeth: String = "")

private fun circle(cx: Float, cy: Float, r: Float): String =
    "M${cx + r} ${cy}a$r $r 0 1 1 ${-2 * r} 0a$r $r 0 1 1 ${2 * r} 0z"

private fun roundRect(x: Float, y: Float, w: Float, h: Float, r: Float): String =
    "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 ${-r} ${r}h${-(w - 2 * r)}" +
        "a$r $r 0 0 1 ${-r} ${-r}v${-(h - 2 * r)}a$r $r 0 0 1 $r ${-r}z"

/** A dot drawn with the stroke's round cap. */
private fun dot(x: Float, y: Float): String = "M$x ${y}h.01"

/** Every glyph the dial can draw. The first twelve come straight from the mockup's `<defs>`. */
enum class DialIcon(val data: GlyphData) {
    TODAY(GlyphData("M-9 4H9M-5 4a5 5 0 0 1 10 0M0-8v3M-8.5-3.5l2.2 2.2M8.5-3.5 6.3-1.3M-4 8H4")),
    WEATHER(GlyphData("M-5.5 2.5a4 4 0 0 1 .6-7.9 5.4 5.4 0 0 1 10.3 1.2 3.4 3.4 0 0 1-.4 6.7zM-4 6l-1 3M0 6l-1 3M4 6 3 9")),
    CALENDAR(GlyphData(roundRect(-7.5f, -6.5f, 15f, 14f, 2f) + "M-7.5-2h15M-3.5-9v4M3.5-9v4", fill = circle(3f, 3f, 1.3f))),
    CLAUDE(GlyphData("M0-9V9M-9 0H9M-6.4-6.4 6.4 6.4M6.4-6.4-6.4 6.4M-3.4-8.3 3.4 8.3M8.3-3.4-8.3 3.4")),
    MAPS(GlyphData("M0 9.5C-4 4.5-6.5 1.5-6.5-2.5a6.5 6.5 0 0 1 13 0C6.5 1.5 4 4.5 0 9.5z" + circle(0f, -2.5f, 2.2f))),
    STOPWATCH(GlyphData(circle(0f, 1.5f, 7.5f) + "M-2.5-9.5h5M0-9.5V-6M0 1.5l3.2-3.6")),
    ALARM(GlyphData("M-6.5 5.5c1.5-1.5 1.5-3 1.5-5.5a5 5 0 0 1 10 0c0 2.5 0 4 1.5 5.5zM-1.8 8.5a2 2 0 0 0 3.6 0M0-8v-1.5")),
    TAILSCALE(
        GlyphData(
            stroke = circle(-6f, -6f, 1.5f) + circle(0f, -6f, 1.5f) + circle(6f, -6f, 1.5f) + circle(-6f, 6f, 1.5f) + circle(6f, 6f, 1.5f),
            fill = circle(-6f, 0f, 1.9f) + circle(0f, 0f, 1.9f) + circle(6f, 0f, 1.9f) + circle(0f, 6f, 1.9f),
        ),
    ),
    ROOT(GlyphData("M-3-8-5 8M5-8 3 8M-8-3H8M-8.5 3H7.5")),
    SETTINGS(GlyphData(circle(0f, 0f, 3f), teeth = circle(0f, 0f, 7.6f))),
    STORE(GlyphData("M-5.5-8.5 8 0-5.5 8.5z")),
    /** The style switcher: the half-and-half disc that stands for "appearance". */
    STYLES(GlyphData(circle(0f, 0f, 7.8f), fill = "M0-4.8a4.8 4.8 0 0 1 0 9.6z")),

    // Drawn for this launcher in the same hand, for the apps a watch usually carries.
    PHONE(GlyphData("M-5.5-7.5h3l1.5 4-2 1.5a9 9 0 0 0 5 5l1.5-2 4 1.5v3a1.5 1.5 0 0 1-1.6 1.5A13.5 13.5 0 0 1-7-6a1.5 1.5 0 0 1 1.5-1.5z")),
    CONTACTS(GlyphData(circle(0f, -4.3f, 3.4f) + "M-7.5 8.5a7.5 6.5 0 0 1 15 0")),
    MESSAGES(GlyphData("M-6.5-7.5h13a2 2 0 0 1 2 2v7.5a2 2 0 0 1-2 2H-2l-4 4v-4h-.5a2 2 0 0 1-2-2v-7.5a2 2 0 0 1 2-2z")),
    TIMER(GlyphData("M-6.5-9h13M-6.5 9h13M-4.5-9v2.5L0 0l-4.5 6.5V9M4.5-9v2.5L0 0l4.5 6.5V9")),
    HEALTH(GlyphData("M0 8.5C-10.5 2-9-7-4.2-7-2.2-7-.8-5.8 0-4.3.8-5.8 2.2-7 4.2-7 9-7 10.5 2 0 8.5z")),
    MUSIC(GlyphData(circle(-5f, 6f, 2.5f) + circle(4.5f, 4f, 2.5f) + "M-2.5 6V-6.5l9.5-2V4")),
    FLASHLIGHT(GlyphData("M-4.5-9h9v3.5l-2.2 3V9h-4.6V-2.5l-2.2-3zM-4.5-5.5h9M0 1v2.5")),
    CAMERA(GlyphData("M-8.5-4.5h3.7l1.6-2.5h6.4l1.6 2.5h3.7V7h-17z" + circle(0f, 1f, 3.2f))),
    WALLET(GlyphData(roundRect(-8.5f, -6f, 17f, 12f, 2f) + "M-8.5-2h17M-5 2.5h4")),
    CLOCK(GlyphData(circle(0f, 0f, 8f) + "M0-4.5V0l3 2")),
    CALCULATOR(
        GlyphData(
            roundRect(-6f, -8.5f, 12f, 17f, 2f) + "M-3-5h6" +
                dot(-3f, 0f) + dot(0f, 0f) + dot(3f, 0f) + dot(-3f, 4f) + dot(0f, 4f) + dot(3f, 4f),
        ),
    ),
    COMPASS(GlyphData(circle(0f, 0f, 8f) + "M3.8-3.8 1.3 1.3-3.8 3.8-1.3-1.3z")),
    NOTES(GlyphData("M-6.5-8.5h8.5l4.5 4.5V8.5h-13zM2-8.5V-4h4.5M-3.5 0h7M-3.5 4h7")),
    SEARCH(GlyphData(circle(-1.5f, -1.5f, 5.8f) + "M2.7 2.7 8.5 8.5")),
    MICROPHONE(GlyphData("M-2.7-6a2.7 2.7 0 0 1 5.4 0v4a2.7 2.7 0 0 1-5.4 0zM-6.2-2a6.2 6.2 0 0 0 12.4 0M0 4.2V8.5M-3 8.5h6")),
    /** A waveform: the voice recorder, so it is not mistaken for the assistant's microphone. */
    RECORDER(GlyphData("M-8-2v4M-4-5.5v11M0-8.5v17M4-4.5v9M8-2v4")),
    MAIL(GlyphData(roundRect(-8.5f, -6f, 17f, 12f, 2f) + "M-8-5 0 1.5 8-5")),
    PHOTOS(GlyphData(roundRect(-8.5f, -6.5f, 17f, 13f, 2f) + "M-8.5 3.5l4.5-4.5 4 4 2.5-2.5 6 5.5" + circle(3.5f, -2.5f, 1.2f))),
    BROWSER(GlyphData(circle(0f, 0f, 8f) + "M-8 0H8M0-8c-4.3 4.3-4.3 11.7 0 16M0-8c4.3 4.3 4.3 11.7 0 16")),
}

/**
 * The glyph of every slot of the ring; null where the slot shows a monogram instead. A glyph
 * appears once: if two apps would get the same one, the first (the most used) keeps it and the
 * other shows its initial, so no two slots of the ring look alike for different apps.
 */
fun slotIcons(slots: List<DialSlot>): List<DialIcon?> {
    val taken = HashSet<DialIcon>()
    // The dial's own two slots come first: no app may take the glyph of "Hoy" or of the switcher.
    taken += DialIcon.TODAY
    taken += DialIcon.STYLES
    return slots.map { slot ->
        when (slot) {
            DialSlot.Today -> DialIcon.TODAY
            DialSlot.Styles -> DialIcon.STYLES
            is DialSlot.App -> dialIcon(slot.app)?.takeIf { taken.add(it) }
        }
    }
}

/** The initial that stands for an app without a glyph: its first letter or digit, upper case. */
fun monogram(label: String): String =
    label.firstOrNull { it.isLetterOrDigit() }?.uppercase() ?: "·"

/** The glyph for [app], or null when the dial does not recognise it and shows its monogram. */
fun dialIcon(app: AppInfo): DialIcon? {
    val pkg = app.packageName.lowercase()
    val activity = app.activityName.lowercase()
    val label = app.label.lowercase()
    fun pkgHas(vararg words: String) = words.any { it in pkg }
    fun labelIs(vararg words: String) = words.any { label == it || label.startsWith("$it ") }
    // The kinds the dial has live data for decide first, so glyph and datum always agree.
    when (appKind(app)) {
        AppKind.WEATHER -> return DialIcon.WEATHER
        AppKind.CALENDAR -> return DialIcon.CALENDAR
        AppKind.TAILSCALE -> return DialIcon.TAILSCALE
        AppKind.ROOT -> return DialIcon.ROOT
        AppKind.SETTINGS -> return DialIcon.SETTINGS
        AppKind.CLAUDE -> return DialIcon.CLAUDE
        AppKind.HEALTH -> return DialIcon.HEALTH
        AppKind.OTHER -> Unit
    }
    return when {
        // "Buscar mi teléfono" is a search, not the phone.
        labelIs("buscar", "busca", "encontrar", "find") -> DialIcon.SEARCH
        labelIs("mapas", "maps") || pkgHas(".maps") -> DialIcon.MAPS
        labelIs("cronómetro", "cronometro", "stopwatch") || "stopwatch" in activity -> DialIcon.STOPWATCH
        labelIs("temporizador", "timer") || "timer" in activity -> DialIcon.TIMER
        labelIs("alarma", "alarmas", "alarm", "alarms") || "alarm" in activity -> DialIcon.ALARM
        labelIs("reloj", "clock", "reloj mundial") || pkgHas("deskclock", "worldclock") -> DialIcon.CLOCK
        labelIs("teléfono", "telefono", "phone", "llamadas") || pkgHas("dialer") -> DialIcon.PHONE
        labelIs("contactos", "contacts") || pkgHas(".contacts") -> DialIcon.CONTACTS
        labelIs("mensajes", "messages", "sms") || pkgHas("messaging") -> DialIcon.MESSAGES
        labelIs("play store", "google play", "tienda") || pkg == "com.android.vending" -> DialIcon.STORE
        labelIs("música", "musica", "music", "spotify") || pkgHas("music", "spotify") -> DialIcon.MUSIC
        labelIs("linterna", "flashlight") || pkgHas("flashlight", "torch") -> DialIcon.FLASHLIGHT
        labelIs("cámara", "camara", "camera") || pkgHas("camera") -> DialIcon.CAMERA
        labelIs("cartera", "wallet", "pay") || pkgHas("wallet") -> DialIcon.WALLET
        labelIs("calculadora", "calculator") || pkgHas("calculator") -> DialIcon.CALCULATOR
        labelIs("brújula", "brujula", "compass") || pkgHas("compass") -> DialIcon.COMPASS
        labelIs("notas", "notes", "keep", "recordatorios", "reminders") || pkgHas(".keep") -> DialIcon.NOTES
        labelIs("grabadora", "recorder") || pkgHas("recorder") -> DialIcon.RECORDER
        labelIs("asistente", "assistant") || pkgHas("assistant") -> DialIcon.MICROPHONE
        labelIs("correo", "gmail", "mail") || pkg == "com.google.android.gm" || pkgHas("mail") -> DialIcon.MAIL
        labelIs("fotos", "photos", "galería", "galeria", "gallery") || pkgHas("photos", "gallery") -> DialIcon.PHOTOS
        labelIs("navegador", "browser", "chrome", "internet") || pkgHas("browser", "chrome") -> DialIcon.BROWSER
        else -> null
    }
}

package dev.caio.watchlauncher.style.constelacion

/** The Spanish words of strings.xml, repeated here so the pure text functions can be tested without resources. */
internal fun testWords(): Words = Words(
    calendarNoPermission = "agenda sin permiso",
    noPermission = "sin permiso",
    tapToAllow = "toca para permitir",
    noCalendar = "sin calendario",
    noCalendarDetail = "añade uno al reloj",
    free = "nada pendiente",
    next24h = "en las próximas 24 h",
    allDay = "todo el día",
    nowUntil = "ahora, hasta las %s",
    until = "hasta las %s",
    tomorrow = "mañana",
    noLight = "sin datos de luz",
    lightUntil = "luz hasta %s",
    sunriseAt = "amanece a las %s",
    sunriseAround = "amanece hacia las %s",
    stepsPrompt = "+ pasos",
    noSteps = "sin datos de pasos",
    noWeather = "sin datos del tiempo",
    tunnelUp = "conectado",
    tunnelDown = "desconectado",
    rootLocked = "cerrado",
    rootOpen = "abierto en la red",
    rootUnknown = "no responde",
    noClaude = "sin sesión",
    battery = "batería %s",
    charging = "cargando",
    noBattery = "sin datos de batería",
    noAlarm = "sin alarmas",
    switchFrom = "%s · cambiar",
    styleName = "Constelación",
    switcherLabel = "Estilos",
    neverOpened = "sin estrenar",
    openedOnce = "abierta 1 vez",
    openedMany = "abierta %d veces",
    emptySky = "cielo vacío",
    constellations = mapOf(
        Constellation.DIA to "Día",
        Constellation.FUERA to "Fuera",
        Constellation.TALLER to "Taller",
        Constellation.SISTEMA to "Sistema",
    ),
    condition = { it.name.lowercase() },
)

/**
 * A stand-in for measuring Radio Canada, close to what the real cuts measure: every character is
 * .43 em wide, .405 em in a narrow cut and .47 em in the tracked capitals of the kicker.
 */
internal val fakeType: TextWidth = { text, face, size ->
    text.length * size * when {
        face == Face.KICKER -> 0.47f
        face.width < 80f -> 0.405f
        else -> 0.43f
    }
}

/** A stand-in for measuring a name: every character is .38 em wide. */
internal val fakeName: (String, Float) -> Float = { text, size -> text.length * size * 0.38f }

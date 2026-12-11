package dev.caio.watchlauncher.style.constelacion

import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.SPANISH
import dev.caio.watchlauncher.core.mostUsed
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/*
 * Pure model of the apps sky. Every length is in mockup units: the mockup is drawn on a 360 x 360
 * square, and the screen scales that square to its own size. Angles are clock degrees (0 = up,
 * clockwise), measured around the pole of the sky.
 */

/** The four constellations of the mockup, in the order the bezel walks them. */
enum class Constellation { DIA, FUERA, TALLER, SISTEMA }

/** What an app is about, as far as the launcher has a live datum for it. */
enum class AppRole { CALENDAR, CLOCK, WEATHER, FITNESS, TAILSCALE, ROOT, CLAUDE, SETTINGS, OTHER }

private fun AppInfo.haystack(): String = "$packageName $label".lowercase(SPANISH)

private fun String.hasAny(vararg tokens: String): Boolean = tokens.any { contains(it) }

/** Guessed from the package and the label; [AppRole.OTHER] when nothing matches. */
fun roleOf(app: AppInfo): AppRole {
    val h = app.haystack()
    return when {
        h.hasAny("tailscale") -> AppRole.TAILSCALE
        h.hasAny("rootctl", "magisk", "supersu") || app.label.trim().equals("root", ignoreCase = true) -> AppRole.ROOT
        h.hasAny("claude", "anthropic") -> AppRole.CLAUDE
        h.hasAny("calendar", "agenda") -> AppRole.CALENDAR
        h.hasAny("weather", "tiempo", "clima", "meteo") -> AppRole.WEATHER
        h.hasAny("fitness", "health", "salud", "pasos", "strava") -> AppRole.FITNESS
        h.hasAny("clock", "reloj", "alarm", "cronómetro", "cronometro", "stopwatch", "timer", "temporizador") -> AppRole.CLOCK
        h.hasAny("settings", "ajustes") -> AppRole.SETTINGS
        else -> AppRole.OTHER
    }
}

/** The constellation an app belongs to. Anything the launcher cannot place goes to [Constellation.SISTEMA]. */
fun constellationOf(app: AppInfo): Constellation {
    val h = app.haystack()
    return when (roleOf(app)) {
        AppRole.CALENDAR, AppRole.CLOCK -> Constellation.DIA
        AppRole.WEATHER, AppRole.FITNESS -> Constellation.FUERA
        AppRole.TAILSCALE, AppRole.ROOT, AppRole.CLAUDE -> Constellation.TALLER
        AppRole.SETTINGS -> Constellation.SISTEMA
        AppRole.OTHER -> when {
            h.hasAny(
                "keep", "notes", "notas", "tasks", "tareas", "reminder", "recordator", "contacts", "contactos",
                "messag", "mensajes", "dialer", "phone", "teléfono", "telefono", "mail", "correo",
            ) -> Constellation.DIA
            h.hasAny(
                "maps", "mapas", "wallet", "music", "música", "musica", "spotify", "translate", "traduc",
                "compass", "brújula", "brujula", "camera", "cámara", "camara", "transit", "podcast", "youtube",
            ) -> Constellation.FUERA
            h.hasAny("termux", "terminal", "ssh", "github", "dev.caio.", "shizuku", "developer") -> Constellation.TALLER
            else -> Constellation.SISTEMA
        }
    }
}

/** Key of the star that opens the style switcher instead of an app. */
const val SWITCHER_KEY: String = "constelacion:switcher"

/** One star of the sky: an app, or the style switcher when [app] is null. */
data class Star(
    val key: String,
    val label: String,
    val constellation: Constellation,
    val app: AppInfo?,
    /** Position around the pole when the sky is not turned; star 0 is at 0, the next ones counter-clockwise. */
    val angle: Float,
    /** Distance from the pole: the more the app is used, the nearer. */
    val radius: Float,
    /** Radius of the dot: the more the app is used, the bigger. */
    val size: Float,
    /** 0 (never opened) to 1 (the most opened app). */
    val brightness: Float,
)

/** The whole sky. Stars of one constellation are contiguous; [step] is the turn between two neighbours. */
class Sky(val stars: List<Star>, val step: Float) {

    /** Index of the star with [key], or -1 (home) when [key] is null or no longer installed. */
    fun indexOf(key: String?): Int = if (key == null) -1 else stars.indexOfFirst { it.key == key }

    /** How far the sky must be turned (clockwise degrees, 0..360) to put star [index] on the meridian. */
    fun rotationFor(index: Int): Float = if (index in stars.indices) -stars[index].angle else 0f

    companion object {
        const val RADIUS_MIN = 48f
        const val RADIUS_MAX = 112f
        const val SIZE_MIN = 1.8f
        const val SIZE_MAX = 4.6f
        /** Neighbours are never further apart than in the mockup, however few apps there are. */
        const val MAX_STEP = 30f
        /** Empty room between two constellations, in steps. */
        const val GROUP_GAP = 0.6f
        /** Half side of the box the reticle keeps free of labels. */
        const val RETICLE = 20f
        const val LABEL_MAX_CHARS = 11
        const val MAX_LABELS = 12
        /** How many stars on each side of the selected one are named inside its constellation. */
        const val NAMED_NEIGHBOURS = 4
        /** Radius of the reticle ring around the selected star. */
        const val RETICLE_RADIUS = 17f

        // Neighbours alternate between three depths so that a crowded sky does not become a ring.
        internal val STAGGER = floatArrayOf(0f, 22f, 11f)
    }
}

/**
 * Lays out every app as a star, plus the style switcher as the last star of Sistema.
 * Inside a constellation the most used app comes first.
 */
fun buildSky(apps: List<AppInfo>, switcherLabel: String): Sky {
    val ranked = apps.mostUsed()
    val top = max(1, ranked.maxOfOrNull { it.launchCount } ?: 0)
    val usageSpan = Sky.RADIUS_MAX - Sky.RADIUS_MIN - Sky.STAGGER.max()

    class Seed(val key: String, val label: String, val group: Constellation, val app: AppInfo?, val slot: Float, val place: Int)

    val seeds = ArrayList<Seed>(ranked.size + 1)
    var cursor = 0f
    var groups = 0
    for (group in Constellation.values()) {
        val members = ranked.filter { constellationOf(it) == group }
        var place = 0
        for (app in members) seeds += Seed(app.key, app.label, group, app, cursor++, place++)
        if (group == Constellation.SISTEMA) seeds += Seed(SWITCHER_KEY, switcherLabel, group, null, cursor++, place++)
        if (place > 0) {
            groups++
            cursor += Sky.GROUP_GAP
        }
    }
    // A single constellation needs no gap before it wraps onto itself.
    val turn = if (groups > 1) cursor else cursor - Sky.GROUP_GAP
    val step = min(Sky.MAX_STEP, 360f / max(1f, turn))

    val stars = seeds.map { seed ->
        val brightness = seed.app?.let { sqrt(it.launchCount.coerceAtLeast(0) / top.toFloat()) } ?: 0f
        Star(
            key = seed.key,
            label = seed.label,
            constellation = seed.group,
            app = seed.app,
            angle = if (seed.slot == 0f) 0f else -seed.slot * step,
            radius = Sky.RADIUS_MIN + usageSpan * (1f - brightness) + Sky.STAGGER[seed.place % Sky.STAGGER.size],
            size = Sky.SIZE_MIN + (Sky.SIZE_MAX - Sky.SIZE_MIN) * brightness,
            brightness = brightness,
        )
    }
    return Sky(stars, step)
}

/**
 * One bezel step on the ring "home, star 0 .. star count-1, home". `null` is home.
 * A [current] that no longer exists counts as home.
 */
fun stepSelection(count: Int, current: Int?, step: Int): Int? {
    if (count <= 0) return null
    val position = if (current != null && current in 0 until count) current + 1 else 0
    val next = Math.floorMod(position + step, count + 1)
    return if (next == 0) null else next - 1
}

/** The signed turn from [from] to [to] by the short way, in (-180, 180]. */
fun shortestTurn(from: Float, to: Float): Float {
    val delta = (to - from) % 360f
    return when {
        delta > 180f -> delta - 360f
        delta <= -180f -> delta + 360f
        else -> delta
    }
}

/** Fixed points of the sky screen, in mockup units. */
object SkyGeometry {
    const val SIZE = 360f
    const val CENTER = 180f
    const val POLE_X = 180f
    const val POLE_Y = 140f
    /** Height of the horizon at the left and right edges, and how much it rises in the middle. */
    const val HORIZON_EDGE = 246f
    const val HORIZON_RISE = 7f

    /** The horizon is the curve `M0 246 Q180 232 360 246` of the mockup. */
    fun horizonY(x: Float): Float {
        val t = (x / SIZE).coerceIn(0f, 1f)
        return HORIZON_EDGE - 4f * HORIZON_RISE * t * (1f - t)
    }

    fun starX(radius: Float, clockDegrees: Float): Float =
        POLE_X + radius * sin(Math.toRadians(clockDegrees.toDouble())).toFloat()

    fun starY(radius: Float, clockDegrees: Float): Float =
        POLE_Y - radius * cos(Math.toRadians(clockDegrees.toDouble())).toFloat()

    /** True when a point is in the sky: above the horizon (by [margin]) and on the round screen. */
    fun isVisible(x: Float, y: Float, margin: Float = 0f): Boolean {
        val dx = x - CENTER
        val dy = y - CENTER
        return y < horizonY(x) - margin && dx * dx + dy * dy < (CENTER - margin) * (CENTER - margin)
    }
}

/**
 * The star a touch at ([x], [y]) means: the nearest visible one within [maxDistance], or -1.
 * [xs]/[ys] hold the current positions of the first [count] stars.
 */
fun nearestStar(xs: FloatArray, ys: FloatArray, count: Int, x: Float, y: Float, maxDistance: Float): Int {
    var best = -1
    var bestSq = maxDistance * maxDistance
    for (i in 0 until min(count, min(xs.size, ys.size))) {
        if (!SkyGeometry.isVisible(xs[i], ys[i])) continue
        val dx = xs[i] - x
        val dy = ys[i] - y
        val sq = dx * dx + dy * dy
        if (sq <= bestSq) {
            bestSq = sq
            best = i
        }
    }
    return best
}

/** The name written next to a star: short, cut with an ellipsis. The full name is shown under the horizon. */
fun skyLabel(label: String, maxChars: Int = Sky.LABEL_MAX_CHARS): String {
    val clean = label.trim()
    return if (clean.length <= maxChars) clean else clean.take(maxChars - 1).trimEnd() + "…"
}

/** Where each star's label goes: offset of its top-left corner from the star, NaN when it is not drawn. */
class LabelPlan(val dx: FloatArray, val dy: FloatArray)

/**
 * Chooses which stars are named in the sky when star [selected] is on the meridian, and where.
 * Labels never overlap each other, a star, the reticle or the horizon. The selected constellation is
 * named first (nearest neighbours first), then the brightest stars of the others.
 * [widths] and [height] are the measured label sizes.
 */
fun placeLabels(sky: Sky, selected: Int, widths: FloatArray, height: Float, maxLabels: Int = Sky.MAX_LABELS): LabelPlan {
    val n = sky.stars.size
    val dx = FloatArray(n) { Float.NaN }
    val dy = FloatArray(n) { Float.NaN }
    if (selected !in 0 until n) return LabelPlan(dx, dy)

    val rotation = sky.rotationFor(selected)
    val xs = FloatArray(n) { SkyGeometry.starX(sky.stars[it].radius, sky.stars[it].angle + rotation) }
    val ys = FloatArray(n) { SkyGeometry.starY(sky.stars[it].radius, sky.stars[it].angle + rotation) }
    val group = sky.stars[selected].constellation
    val order = (0 until n)
        .filter { it != selected && it < widths.size && SkyGeometry.isVisible(xs[it], ys[it], margin = 4f) }
        // In a crowded constellation only the nearest neighbours are named; the rest wait their turn.
        .filter { sky.stars[it].constellation != group || abs(it - selected) <= Sky.NAMED_NEIGHBOURS }
        .sortedWith(
            compareBy<Int> { if (sky.stars[it].constellation == group) 0 else 1 }
                .thenBy { if (sky.stars[it].constellation == group) abs(it - selected).toFloat() else -sky.stars[it].brightness }
                .thenBy { abs(xs[it] - SkyGeometry.POLE_X) },
        )

    // Placed rectangles, four floats each: left, top, right, bottom.
    val placed = FloatArray(maxLabels * 4)
    var count = 0
    val reticleY = ys[selected]

    fun fits(i: Int, left: Float, top: Float): Boolean {
        val right = left + widths[i]
        val bottom = top + height
        // On the round screen and above the horizon (highest in the middle).
        val limit = SkyGeometry.CENTER - 6f
        val farX = max(abs(left - SkyGeometry.CENTER), abs(right - SkyGeometry.CENTER))
        val farY = max(abs(top - SkyGeometry.CENTER), abs(bottom - SkyGeometry.CENTER))
        if (farX * farX + farY * farY > limit * limit) return false
        if (bottom > SkyGeometry.horizonY(SkyGeometry.CENTER.coerceIn(left, right)) - 3f) return false
        // Clear of the reticle.
        if (left < SkyGeometry.POLE_X + Sky.RETICLE && right > SkyGeometry.POLE_X - Sky.RETICLE &&
            top < reticleY + Sky.RETICLE && bottom > reticleY - Sky.RETICLE
        ) return false
        // Clear of the labels already placed.
        for (p in 0 until count) {
            val o = p * 4
            if (left < placed[o + 2] + 2f && right > placed[o] - 2f && top < placed[o + 3] + 1f && bottom > placed[o + 1] - 1f) return false
        }
        // Clear of every other star.
        for (s in 0 until n) {
            if (s == i) continue
            val pad = sky.stars[s].size + 2f
            if (xs[s] > left - pad && xs[s] < right + pad && ys[s] > top - pad && ys[s] < bottom + pad) return false
        }
        return true
    }

    for (i in order) {
        if (count == maxLabels) break
        val w = widths[i]
        val size = sky.stars[i].size
        // Below, above, right, left of the star.
        for (side in 0 until 4) {
            val ox = when (side) { 0, 1 -> -w / 2f; 2 -> size + 6f; else -> -size - 6f - w }
            val oy = when (side) { 0 -> size + 5f; 1 -> -size - 5f - height; else -> -height / 2f }
            if (fits(i, xs[i] + ox, ys[i] + oy)) {
                dx[i] = ox
                dy[i] = oy
                val o = count * 4
                placed[o] = xs[i] + ox
                placed[o + 1] = ys[i] + oy
                placed[o + 2] = xs[i] + ox + w
                placed[o + 3] = ys[i] + oy + height
                count++
                break
            }
        }
    }
    return LabelPlan(dx, dy)
}

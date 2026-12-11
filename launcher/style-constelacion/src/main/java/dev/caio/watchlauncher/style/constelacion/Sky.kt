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
enum class AppRole { CALENDAR, ALARM, WEATHER, FITNESS, TAILSCALE, ROOT, CLAUDE, SETTINGS, OTHER }

private fun AppInfo.haystack(): String = "$packageName $activityName $label".lowercase(SPANISH)

private fun String.hasAny(vararg tokens: String): Boolean = tokens.any { contains(it) }

/** The other faces of a clock app: they belong with the day but have no alarm to tell. */
private fun AppInfo.isTimer(): Boolean =
    "$activityName $label".lowercase(SPANISH).hasAny("cronómetro", "cronometro", "stopwatch", "timer", "temporizador")

/** Guessed from the package, the activity and the label; [AppRole.OTHER] when nothing matches. */
fun roleOf(app: AppInfo): AppRole {
    val h = app.haystack()
    return when {
        h.hasAny("tailscale") -> AppRole.TAILSCALE
        h.hasAny("rootctl", "magisk", "supersu") || app.label.trim().equals("root", ignoreCase = true) -> AppRole.ROOT
        h.hasAny("claude", "anthropic") -> AppRole.CLAUDE
        h.hasAny("calendar", "agenda") -> AppRole.CALENDAR
        h.hasAny("weather", "tiempo", "clima", "meteo") -> AppRole.WEATHER
        h.hasAny("fitness", "health", "salud", "pasos", "strava") -> AppRole.FITNESS
        app.isTimer() -> AppRole.OTHER
        h.hasAny("clock", "reloj", "alarm") -> AppRole.ALARM
        h.hasAny("settings", "ajustes") -> AppRole.SETTINGS
        else -> AppRole.OTHER
    }
}

/** The constellation an app belongs to. Anything the launcher cannot place goes to [Constellation.SISTEMA]. */
fun constellationOf(app: AppInfo): Constellation {
    val h = app.haystack()
    return when (roleOf(app)) {
        AppRole.CALENDAR, AppRole.ALARM -> Constellation.DIA
        AppRole.WEATHER, AppRole.FITNESS -> Constellation.FUERA
        AppRole.TAILSCALE, AppRole.ROOT, AppRole.CLAUDE -> Constellation.TALLER
        AppRole.SETTINGS -> Constellation.SISTEMA
        AppRole.OTHER -> when {
            app.isTimer() || h.hasAny(
                "keep", "notes", "notas", "tasks", "tareas", "reminder", "recordator", "contacts", "contactos",
                "messag", "mensajes", "dialer", "phone", "teléfono", "telefono", "mail", "correo", "deskclock",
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
        /** The reticle of the farthest star still clears the meridian mark at the top of the screen. */
        const val RADIUS_MAX = 104f
        const val SIZE_MIN = 2f
        const val SIZE_MAX = 4.6f
        /** The star in the reticle is never smaller than this, however little its app is used. */
        const val SELECTED_SIZE = 4.5f
        const val SELECTED_HALO = 11f
        /** Neighbours are never further apart than in the mockup, however few apps there are. */
        const val MAX_STEP = 30f
        /** Empty room between two constellations, in steps. */
        const val GROUP_GAP = 0.6f
        /** No two star centres are nearer than this: each one stays a dot of its own. */
        const val MIN_SEPARATION = 22f
        /** Half side of the box the reticle keeps free of labels. */
        const val RETICLE = 21f
        const val LABEL_MAX_CHARS = 11
        /** The stars before and after the selected one, and the nearest of its constellation. */
        const val MAX_LABELS = 6
        /** From a star's centre to the near edge of its label. */
        const val LABEL_GAP = 10f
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

    // Each star goes as near its wished depth as the stars already placed allow.
    val xs = FloatArray(seeds.size)
    val ys = FloatArray(seeds.size)
    val stars = ArrayList<Star>(seeds.size)
    for ((i, seed) in seeds.withIndex()) {
        val brightness = seed.app?.let { sqrt(it.launchCount.coerceAtLeast(0) / top.toFloat()) } ?: 0f
        val angle = if (seed.slot == 0f) 0f else -seed.slot * step
        val wished = Sky.RADIUS_MIN + usageSpan * (1f - brightness) + Sky.STAGGER[seed.place % Sky.STAGGER.size]
        val radius = settleRadius(wished, angle, xs, ys, i)
        xs[i] = SkyGeometry.starX(radius, angle)
        ys[i] = SkyGeometry.starY(radius, angle)
        stars += Star(
            key = seed.key,
            label = seed.label,
            constellation = seed.group,
            app = seed.app,
            angle = angle,
            radius = radius,
            size = Sky.SIZE_MIN + (Sky.SIZE_MAX - Sky.SIZE_MIN) * brightness,
            brightness = brightness,
        )
    }
    return Sky(stars, step)
}

/**
 * The depth nearest to [wished] at which a star at [angle] keeps [Sky.MIN_SEPARATION] from the
 * first [count] stars placed at ([xs], [ys]); when the sky is too crowded for that, the depth that
 * leaves it the most room.
 */
private fun settleRadius(wished: Float, angle: Float, xs: FloatArray, ys: FloatArray, count: Int): Float {
    fun room(radius: Float): Float {
        val x = SkyGeometry.starX(radius, angle)
        val y = SkyGeometry.starY(radius, angle)
        var nearest = Float.MAX_VALUE
        for (i in 0 until count) {
            val dx = xs[i] - x
            val dy = ys[i] - y
            nearest = min(nearest, dx * dx + dy * dy)
        }
        return sqrt(nearest)
    }
    var best = wished
    var bestRoom = room(wished)
    var offset = 2f
    while (bestRoom < Sky.MIN_SEPARATION && offset <= Sky.RADIUS_MAX - Sky.RADIUS_MIN) {
        for (candidate in floatArrayOf(wished + offset, wished - offset)) {
            if (candidate < Sky.RADIUS_MIN || candidate > Sky.RADIUS_MAX) continue
            val r = room(candidate)
            if (r > bestRoom && bestRoom < Sky.MIN_SEPARATION) {
                best = candidate
                bestRoom = r
            }
        }
        offset += 2f
    }
    return best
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

/** Room between two names, so that neighbours never read as one. */
private const val LABEL_GAP_X = 7f
private const val LABEL_GAP_Y = 1f
private const val POLE_CLEARANCE = 14f
/** Blank room above and below the letters inside a measured line of text. */
private const val LINE_PADDING = 3f

/** Where each star's label goes: offset of its top-left corner from the star, NaN when it is not drawn. */
class LabelPlan(val dx: FloatArray, val dy: FloatArray) {
    fun isNamed(index: Int): Boolean = index in dx.indices && !dx[index].isNaN()
}

/**
 * Chooses which stars are named in the sky when star [selected] is on the meridian, and where.
 *
 * The sky is not a list: only the stars the next turns of the bezel reach are named, that is the one
 * before and the one after the selected star, and then its nearest companions of the same
 * constellation. A name always sits on the outer side of its star (to the right of a star right of
 * the pole, to the left of one left of it), [Sky.LABEL_GAP] from its centre, so the side never has
 * to be guessed. A name that would touch another name, a star, the reticle, the meridian, the
 * horizon or the edge of the screen is not drawn at all. The selected star is named under the horizon.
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
        .filter { abs(it - selected) == 1 || sky.stars[it].constellation == group }
        .sortedBy { abs(it - selected) }

    val placed = ArrayList<TextBox>(maxLabels)
    val reticle = TextBox(
        SkyGeometry.POLE_X - Sky.RETICLE, ys[selected] - Sky.RETICLE,
        SkyGeometry.POLE_X + Sky.RETICLE, ys[selected] + Sky.RETICLE,
    )

    fun fits(i: Int, box: TextBox): Boolean {
        // On the round screen and above the horizon (highest in the middle).
        val limit = SkyGeometry.CENTER - 8f
        val farX = max(abs(box.left - SkyGeometry.CENTER), abs(box.right - SkyGeometry.CENTER))
        val farY = max(abs(box.top - SkyGeometry.CENTER), abs(box.bottom - SkyGeometry.CENTER))
        if (farX * farX + farY * farY > limit * limit) return false
        if (box.bottom > SkyGeometry.horizonY(SkyGeometry.CENTER.coerceIn(box.left, box.right)) - 3f) return false
        if (box.overlaps(reticle)) return false
        if (placed.any { box.overlaps(it, LABEL_GAP_X, LABEL_GAP_Y) }) return false
        // Clear of the meridian, which runs from the top down to the cross that marks the pole.
        if (box.left < SkyGeometry.POLE_X + 4f && box.right > SkyGeometry.POLE_X - 4f && box.top < SkyGeometry.POLE_Y) return false
        // A name beside the cross would read as "+ name".
        if (box.contains(SkyGeometry.POLE_X, SkyGeometry.POLE_Y, POLE_CLEARANCE)) return false
        // Clear of the lit lines of the selected constellation, except the ones that end in this very star.
        for (s in 1 until n) {
            if (sky.stars[s].constellation != group || sky.stars[s - 1].constellation != group) continue
            if (s == i || s - 1 == i) continue
            if (box.crosses(xs[s - 1], ys[s - 1], xs[s], ys[s], pad = 1f)) return false
        }
        // Clear of every other star.
        for (s in 0 until n) {
            if (s != i && box.contains(xs[s], ys[s], pad = sky.stars[s].size + 3f)) return false
        }
        return true
    }

    for (i in order) {
        if (placed.size == maxLabels) break
        val w = widths[i]
        val right = xs[i] >= SkyGeometry.POLE_X
        val ox = if (right) Sky.LABEL_GAP else -Sky.LABEL_GAP - w
        // Level with the star; when that is taken, leaning away from the pole.
        val away = if (ys[i] < SkyGeometry.POLE_Y) -1f else 1f
        val level = -height / 2f
        val lean = (height / 2f - LINE_PADDING) * away
        for (oy in floatArrayOf(level, level + lean)) {
            val box = TextBox(xs[i] + ox, ys[i] + oy + LINE_PADDING, xs[i] + ox + w, ys[i] + oy + height - LINE_PADDING)
            if (fits(i, box)) {
                dx[i] = ox
                dy[i] = oy
                placed += box
                break
            }
        }
    }
    return LabelPlan(dx, dy)
}

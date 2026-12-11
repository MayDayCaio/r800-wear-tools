package dev.caio.watchlauncher.core

import androidx.compose.ui.unit.IntSize
import org.json.JSONException
import org.json.JSONObject
import org.json.JSONTokener
import java.util.Locale
import kotlin.math.floor
import kotlin.math.min

/*
 * Custom mascot packs: the pure rules. A pack is a folder of pictures on the watch, one per pose,
 * that takes the place of Tic (see "Custom mascot packs" in CORE_API.md). Loading and drawing
 * live in MascotPackStore.kt and ChosenMascot.kt.
 */

/** The saved choice that means the built-in mascot. A pack folder with this name is ignored. */
const val MASCOT_TIC = "tic"

/** Folder of the packs, inside the app's external files dir. */
const val MASCOT_PACKS_FOLDER = "mascots"

/** Optional settings file of a pack. */
const val MASCOT_PACK_CONFIG = "pack.json"

/** A file larger than this is not decoded. */
const val MASCOT_PACK_MAX_BYTES = 2L * 1024 * 1024

/** A pose with more frames than this is not decoded. */
const val MASCOT_PACK_MAX_FRAMES = 64

/** Longest pack name kept from pack.json. */
const val MASCOT_PACK_NAME_MAX = 40

/** Fastest a pack may animate: the watch's CPU is weak, and [rememberMascotFrame] stops at 12. */
const val MASCOT_PACK_MAX_FPS = 12

enum class MascotPackScale { FIT, INTEGER }

enum class MascotFileKind(val extension: String) { GIF("gif"), PNG("png") }

/** One picture of a pack, by its real file name. */
data class MascotPackFile(val name: String, val kind: MascotFileKind)

/** What pack.json says, with every field already defaulted. */
data class MascotPackConfig(val name: String?, val fps: Int, val scale: MascotPackScale)

/**
 * A pack found on the watch. [files] has, per pose, the file to draw: its own, else the idle one;
 * a pose absent from it is drawn as Tic. [own] are the poses with a file of their own.
 */
data class MascotPackInfo(
    /** The folder name: what the preference saves. */
    val id: String,
    /** pack.json's name, else the folder name. */
    val name: String,
    val fps: Int,
    val scale: MascotPackScale,
    val files: Map<MascotPose, MascotPackFile>,
    val own: Set<MascotPose>,
    /** Sizes and times of its files when it was scanned: a pack changed by adb push is decoded again. */
    val stamp: String = "",
) {
    /** Poses without a file of their own. */
    val missing: Set<MascotPose> get() = MascotPose.entries.toSet() - own

    /** A pack without an idle picture is listed as incomplete: its missing moods fall back to Tic. */
    val complete: Boolean get() = MascotPose.IDLE in own

    /** The file for [mood], mapped to a pose exactly like the built-in mascot ([mascotPose]); null = Tic. */
    fun fileFor(mood: MascotMood, night: Boolean): MascotPackFile? = files[mascotPose(mood, night)]
}

/** "idle" for [MascotPose.IDLE]: a pose's picture is "<base>.gif" or "<base>.png". */
fun mascotPackFileBase(pose: MascotPose): String = pose.name.lowercase(Locale.ROOT)

/** Reads pack.json leniently: a missing, broken or odd value falls back to its default on its own. */
fun parseMascotPackConfig(json: String?): MascotPackConfig {
    val obj = try {
        json?.let { JSONTokener(it).nextValue() as? JSONObject }
    } catch (e: JSONException) {
        null
    }
    val name = obj?.optString("name", "")?.trim()?.take(MASCOT_PACK_NAME_MAX)?.takeIf { it.isNotEmpty() }
    val fps = obj?.opt("fps").let { it as? Number }?.toInt()?.coerceIn(1, MASCOT_PACK_MAX_FPS) ?: MASCOT_FPS
    val scale = when (obj?.optString("scale", "")?.trim()?.lowercase(Locale.ROOT)) {
        "fit" -> MascotPackScale.FIT
        else -> MascotPackScale.INTEGER
    }
    return MascotPackConfig(name, fps, scale)
}

/** The pack in folder [id] holding [fileNames], with pack.json's text [configJson] if it has one. */
fun resolveMascotPack(id: String, fileNames: Collection<String>, configJson: String?): MascotPackInfo {
    val config = parseMascotPackConfig(configJson)
    val byBase = HashMap<String, MascotPackFile>()
    for (name in fileNames) {
        if (name.startsWith(".")) continue
        val dot = name.lastIndexOf('.')
        if (dot <= 0) continue
        val kind = MascotFileKind.entries.firstOrNull { it.extension.equals(name.substring(dot + 1), ignoreCase = true) } ?: continue
        val base = name.substring(0, dot).lowercase(Locale.ROOT)
        // An animated GIF wins over a PNG strip of the same pose.
        val previous = byBase[base]
        if (previous == null || (kind == MascotFileKind.GIF && previous.kind != MascotFileKind.GIF)) byBase[base] = MascotPackFile(name, kind)
    }
    val own = MascotPose.entries.filter { byBase.containsKey(mascotPackFileBase(it)) }.toSet()
    val idle = byBase[mascotPackFileBase(MascotPose.IDLE)]
    val files = MascotPose.entries.mapNotNull { pose -> (byBase[mascotPackFileBase(pose)] ?: idle)?.let { pose to it } }.toMap()
    return MascotPackInfo(id, config.name ?: id, config.fps, config.scale, files, own)
}

/** The pack folders worth reading among [names], in a stable order: no hidden ones, none called "tic". */
fun mascotPackFolders(names: Collection<String>): List<String> =
    names.filter { it.isNotEmpty() && !it.startsWith(".") && !it.equals(MASCOT_TIC, ignoreCase = true) }
        .sortedWith(String.CASE_INSENSITIVE_ORDER.thenBy { it })

/** Frames in a PNG strip [width] x [height]: square frames side by side. Null if it is not such a strip. */
fun stripFrameCount(width: Int, height: Int): Int? =
    if (width <= 0 || height <= 0 || width % height != 0) null else width / height

/**
 * The size a [frameWidth] x [frameHeight] frame is drawn at in a [boxWidth] x [boxHeight] box.
 * [MascotPackScale.INTEGER]: the largest whole factor that fits; [MascotPackScale.FIT]: as large as
 * fits. Either way a frame larger than the box is shrunk to fit it, keeping its aspect.
 */
fun mascotPackDrawSize(frameWidth: Int, frameHeight: Int, boxWidth: Int, boxHeight: Int, scale: MascotPackScale): IntSize {
    if (frameWidth <= 0 || frameHeight <= 0 || boxWidth <= 0 || boxHeight <= 0) return IntSize(0, 0)
    val whole = min(boxWidth / frameWidth, boxHeight / frameHeight)
    if (scale == MascotPackScale.INTEGER && whole >= 1) return IntSize(frameWidth * whole, frameHeight * whole)
    val k = min(boxWidth.toFloat() / frameWidth, boxHeight.toFloat() / frameHeight)
    return IntSize(
        floor(frameWidth * k + 1e-3f).toInt().coerceIn(1, boxWidth),
        floor(frameHeight * k + 1e-3f).toInt().coerceIn(1, boxHeight),
    )
}

/** The frame shown [elapsedMillis] into a loop whose frames last [delaysMillis]. */
fun mascotPackFrameAt(elapsedMillis: Long, delaysMillis: IntArray): Int {
    if (delaysMillis.isEmpty() || elapsedMillis <= 0) return 0
    val total = delaysMillis.sumOf { it.coerceAtLeast(1).toLong() }
    var t = elapsedMillis % total
    for (i in delaysMillis.indices) {
        t -= delaysMillis[i].coerceAtLeast(1)
        if (t < 0) return i
    }
    return delaysMillis.lastIndex
}

/** A GIF delay of [hundredths] of a second, in ms. 0 and 1 mean "as fast as possible": read as 100 ms, as browsers do. */
fun gifDelayMillis(hundredths: Int): Int = if (hundredths <= 1) 100 else hundredths * 10

/** How often a loop with these delays needs a new picture: its shortest frame, within 1..12 per second. */
fun mascotPackTickFps(delaysMillis: IntArray): Int {
    val shortest = delaysMillis.minOrNull() ?: return MASCOT_FPS
    return (1000 / shortest.coerceAtLeast(1)).coerceIn(1, MASCOT_PACK_MAX_FPS)
}

/** The pack the saved choice [saved] names, if it is still on the watch; null = Tic. */
fun resolveMascotChoice(saved: String?, packs: List<MascotPackInfo>): MascotPackInfo? =
    if (saved == null || saved == MASCOT_TIC) null else packs.firstOrNull { it.id == saved }

/** What the switcher offers, in order: Tic, then the packs. */
fun mascotChoices(packs: List<MascotPackInfo>): List<String> = listOf(MASCOT_TIC) + packs.map { it.id }

/** The choice after [current]; it wraps. A choice no longer there counts as Tic. */
fun nextMascotChoice(current: String?, packs: List<MascotPackInfo>): String {
    val choices = mascotChoices(packs)
    val at = choices.indexOf(resolveMascotChoice(current, packs)?.id ?: MASCOT_TIC)
    return choices[(at + 1) % choices.size]
}

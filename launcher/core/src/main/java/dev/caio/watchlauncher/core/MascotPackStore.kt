package dev.caio.watchlauncher.core

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.IntSize
import java.io.File
import java.io.IOException
import java.util.Collections
import kotlin.math.sqrt

/** The decoded frames of one pose of a pack, each at most as large as the box it was loaded for. */
class MascotStrip(
    val frames: List<ImageBitmap>,
    /** How long each frame stays, ms. */
    val delaysMillis: IntArray,
    /** How often the drawing needs a new picture: the pack's fps for a strip, the shortest delay for a GIF. */
    val tickFps: Int,
) {
    val byteCount: Int get() = frames.sumOf { it.width * it.height * 4 }

    /** The frame at tick [tick] of a clock running at [tickFps]. */
    fun frameAtTick(tick: Int): Int = mascotPackFrameAt(tick.toLong() * 1000L / tickFps, delaysMillis)
}

/** One chosen pack, as the drawing sees it. */
interface MascotPackSource {
    val info: MascotPackInfo

    /** The frames of [pose] for a [box] (px) if they are already decoded: safe on the main thread. */
    fun cached(pose: MascotPose, box: IntSize): MascotStrip?

    /** Decodes the frames of [pose] for a [box]. Blocking: call it off the main thread. Null = draw Tic. */
    fun load(pose: MascotPose, box: IntSize): MascotStrip?
}

/**
 * Finds and decodes mascot packs under [root] (the app's external files dir + "/mascots"; null
 * when that storage is not available). Nothing here throws: a pack or a file that cannot be read
 * is logged once and drawn as Tic. Decoded frames are kept in an LRU cache of [cacheBytes].
 *
 * Memory: one pose never takes more than half of [cacheBytes] once decoded (its frames are shrunk
 * until they fit, with a log line), so every strip can be cached and a pose shown again is not
 * decoded again. The drawing also holds the strips it is showing; they are normally the cached
 * ones, so the worst case is the cache plus the few strips on screen that it has just evicted
 * (each at most half the cache: about 4 MB + 2 MB a box with the defaults).
 */
class MascotPackStore(
    private val root: File?,
    private val log: (String) -> Unit = { Log.w(TAG, it) },
    cacheBytes: Int = DEFAULT_CACHE_BYTES,
) {
    private val logged = Collections.synchronizedSet(HashSet<String>())

    /** Most bytes the decoded frames of one pose may take. */
    private val poseBytes = (cacheBytes / 2).coerceAtLeast(4)

    private val cache = object : LruCache<String, MascotStrip>(cacheBytes) {
        override fun sizeOf(key: String, value: MascotStrip): Int = value.byteCount.coerceAtLeast(1)
    }

    /** Logs [message] the first time [key] fails, never again: the drawing retries on every recomposition. */
    private fun logOnce(key: String, message: String) {
        if (logged.add(key)) log(message)
    }

    /** The packs on the watch, sorted by folder name. Reads only names and pack.json: cheap, but disk, so not on the main thread. */
    fun scan(): List<MascotPackInfo> {
        val dir = root ?: return emptyList()
        return try {
            if (!dir.isDirectory) return emptyList()
            val folders = dir.listFiles()?.filter { it.isDirectory }?.associateBy { it.name } ?: run {
                logOnce("list:${dir.path}", "cannot list ${dir.path}")
                return emptyList()
            }
            mascotPackFolders(folders.keys).mapNotNull { name -> readPack(folders.getValue(name)) }
        } catch (e: SecurityException) {
            logOnce("list:${dir.path}", "cannot read ${dir.path}: ${e.message}")
            emptyList()
        }
    }

    private fun readPack(folder: File): MascotPackInfo? = try {
        val names = folder.list()?.toList() ?: throw IOException("cannot list")
        val config = names.firstOrNull { it.equals(MASCOT_PACK_CONFIG, ignoreCase = true) }?.let { File(folder, it) }
            ?.takeIf { it.isFile && it.length() <= MAX_CONFIG_BYTES }
            ?.readText()
        val stamp = names.sorted().joinToString(";") { File(folder, it).let { f -> "${f.length()}@${f.lastModified()}" } }
        resolveMascotPack(folder.name, names, config).copy(stamp = stamp.hashCode().toString(16)).also { pack ->
            if (!pack.complete) logOnce("incomplete:${pack.id}", "mascot pack '${pack.id}' has no idle picture: its missing moods show Tic")
        }
    } catch (e: IOException) {
        logOnce("pack:${folder.name}", "mascot pack '${folder.name}' cannot be read: ${e.message}")
        null
    } catch (e: SecurityException) {
        logOnce("pack:${folder.name}", "mascot pack '${folder.name}' cannot be read: ${e.message}")
        null
    }

    /** [info] as a [MascotPackSource] sharing this store's cache. */
    fun source(info: MascotPackInfo): MascotPackSource = object : MascotPackSource {
        override val info = info
        override fun cached(pose: MascotPose, box: IntSize) = this@MascotPackStore.cached(info, pose, box)
        override fun load(pose: MascotPose, box: IntSize) = this@MascotPackStore.load(info, pose, box)
    }

    fun cached(info: MascotPackInfo, pose: MascotPose, box: IntSize): MascotStrip? {
        val file = info.files[pose] ?: return null
        return cache.get(key(info, file, box))
    }

    fun load(info: MascotPackInfo, pose: MascotPose, box: IntSize): MascotStrip? {
        val name = info.files[pose] ?: return null
        val file = File(File(root ?: return null, info.id), name.name)
        val where = "${info.id}/${name.name}"
        return try {
            val key = key(info, name, box)
            cache.get(key)?.let { return it }
            if (!file.isFile) {
                logOnce("gone:$where", "mascot file $where is gone: showing Tic")
                return null
            }
            if (file.length() > MASCOT_PACK_MAX_BYTES) {
                logOnce("big:$key", "mascot file $where is ${file.length() / 1024} KB, over the ${MASCOT_PACK_MAX_BYTES / 1024 / 1024} MB limit: showing Tic")
                return null
            }
            val strip = when (name.kind) {
                MascotFileKind.PNG -> decodeStrip(file, info.fps, box, where)
                MascotFileKind.GIF -> decodeGif(file, box, where)
            }
            cache.put(key, strip)
            strip
        } catch (e: MascotFileException) {
            logOnce("bad:$where", "mascot file $where: ${e.message}; showing Tic")
            null
        } catch (e: GifFormatException) {
            logOnce("bad:$where", "mascot file $where: ${e.message}; showing Tic")
            null
        } catch (e: IOException) {
            logOnce("io:$where", "mascot file $where cannot be read: ${e.message}; showing Tic")
            null
        } catch (e: SecurityException) {
            logOnce("io:$where", "mascot file $where cannot be read: ${e.message}; showing Tic")
            null
        } catch (e: OutOfMemoryError) {
            cache.evictAll()
            logOnce("oom:$where", "mascot file $where needs too much memory: showing Tic")
            null
        } catch (e: RuntimeException) {
            logOnce("bad:$where", "mascot file $where cannot be decoded (${e.javaClass.simpleName}): showing Tic")
            null
        }
    }

    private fun key(info: MascotPackInfo, file: MascotPackFile, box: IntSize) =
        "${info.id}/${info.stamp}/${file.name}/${box.width}x${box.height}"

    /**
     * The box the frames of a [count]-frame pose are decoded for: [box], or a smaller square when
     * [count] frames of [box] would take more than [poseBytes]. Logs once when [frame] (the
     * picture's own size) really has to be shrunk below [box] for that.
     */
    private fun poseBox(box: IntSize, count: Int, frame: IntSize, where: String): IntSize {
        val w = box.width.coerceAtLeast(1)
        val h = box.height.coerceAtLeast(1)
        if (count.toLong() * w * h * 4 <= poseBytes) return box
        val side = sqrt(poseBytes / (4.0 * count)).toInt().coerceAtLeast(1)
        val limit = IntSize(minOf(w, side), minOf(h, side))
        if (frame.width > limit.width || frame.height > limit.height) {
            logOnce(
                "shrunk:$where",
                "mascot file $where: $count frames of ${frame.width} x ${frame.height} px need more than " +
                    "${poseBytes / 1024} KB once decoded: shrunk to ${limit.width} x ${limit.height} px",
            )
        }
        return limit
    }

    private fun decodeStrip(file: File, fps: Int, requested: IntSize, where: String): MascotStrip {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw MascotFileException("not a readable PNG")
        val count = stripFrameCount(bounds.outWidth, bounds.outHeight)
            ?: throw MascotFileException("${bounds.outWidth} x ${bounds.outHeight} px is not a strip of square frames (width must be a whole multiple of height)")
        if (count > MASCOT_PACK_MAX_FRAMES) throw MascotFileException("$count frames, over the limit of $MASCOT_PACK_MAX_FRAMES")
        val box = poseBox(requested, count, IntSize(bounds.outHeight, bounds.outHeight), where)
        // Subsample a frame much larger than the box while decoding, so the full strip never sits in memory.
        val target = maxOf(box.width, box.height).coerceAtLeast(1)
        var sample = 1
        while (bounds.outHeight / (sample * 2) >= target ||
            bounds.outWidth.toLong() * bounds.outHeight / (sample.toLong() * sample) > MAX_DECODE_PIXELS
        ) sample *= 2
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inScaled = false
        }
        val strip = BitmapFactory.decodeFile(file.path, options) ?: throw MascotFileException("not a readable PNG")
        val side = strip.height
        if (side <= 0 || strip.width < count * side) {
            strip.recycle()
            throw MascotFileException("frames too small after decoding")
        }
        // The decoder rounds a subsampled size down, so a frame of the sampled strip is
        // strip.width / count px wide, not always a whole number. Frame i starts at the first
        // whole column of its share and is side px square: it never takes columns of the next.
        // (side <= strip.width / count, and the last frame ends at or before the strip's edge.)
        // A one-frame strip may come back as the strip itself: it is then kept, not recycled.
        val bitmaps = List(count) { i ->
            val x = ((i.toLong() * strip.width + count - 1) / count).toInt()
            fitted(Bitmap.createBitmap(strip, x, 0, minOf(side, strip.width - x), side), box, keep = strip)
        }
        if (bitmaps.none { it === strip }) strip.recycle()
        val rate = fps.coerceIn(1, MASCOT_PACK_MAX_FPS)
        return MascotStrip(bitmaps.map { it.asImageBitmap() }, IntArray(count) { 1000 / rate }, rate)
    }

    private fun decodeGif(file: File, requested: IntSize, where: String): MascotStrip {
        val frames = ArrayList<ImageBitmap>()
        var canvasWidth = 0
        var canvasHeight = 0
        val bytes = file.readBytes()
        // The canvas size is in the header: read it before decoding so each frame can become a bitmap.
        if (bytes.size >= 10) {
            canvasWidth = (bytes[6].toInt() and 0xFF) or ((bytes[7].toInt() and 0xFF) shl 8)
            canvasHeight = (bytes[8].toInt() and 0xFF) or ((bytes[9].toInt() and 0xFF) shl 8)
        }
        // Frames are counted first (no pixel decoded) to know how large each may be kept.
        val count = GifDecoder.countFrames(bytes, MASCOT_PACK_MAX_FRAMES)
        val box = poseBox(requested, count, IntSize(canvasWidth, canvasHeight), where)
        val info = GifDecoder.decode(bytes, MASCOT_PACK_MAX_FRAMES, MAX_GIF_PIXELS) { pixels ->
            val full = Bitmap.createBitmap(pixels, canvasWidth, canvasHeight, Bitmap.Config.ARGB_8888)
            frames += fitted(full, box).asImageBitmap()
        }
        return MascotStrip(frames, info.delaysMillis, mascotPackTickFps(info.delaysMillis))
    }

    /** [bitmap] shrunk, nearest neighbour, to fit [box] if it is larger; else as is. Recycles what it replaces. */
    private fun fitted(bitmap: Bitmap, box: IntSize, keep: Bitmap? = null): Bitmap {
        if (bitmap.width <= box.width && bitmap.height <= box.height) return bitmap
        val size = mascotPackDrawSize(bitmap.width, bitmap.height, box.width, box.height, MascotPackScale.FIT)
        val scaled = Bitmap.createScaledBitmap(bitmap, size.width.coerceAtLeast(1), size.height.coerceAtLeast(1), false)
        if (scaled !== bitmap && bitmap !== keep) bitmap.recycle()
        return scaled
    }

    private class MascotFileException(message: String) : IOException(message)

    companion object {
        const val TAG = "MascotPacks"
        /** About 4 MB: every pose of a 64-frame pack at 88 px is 2 MB. */
        const val DEFAULT_CACHE_BYTES = 4 * 1024 * 1024
        private const val MAX_CONFIG_BYTES = 16 * 1024L
        /** Most pixels a PNG strip may have once decoded (subsampled until it fits). */
        private const val MAX_DECODE_PIXELS = 4L * 1024 * 1024
        /** Largest GIF canvas accepted: 1024 x 1024. */
        private const val MAX_GIF_PIXELS = 1024 * 1024
    }
}

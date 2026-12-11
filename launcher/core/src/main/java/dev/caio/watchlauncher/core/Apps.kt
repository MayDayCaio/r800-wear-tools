package dev.caio.watchlauncher.core

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.Collator
import java.util.Locale

/** One launchable activity. Free of Android types so lists of it can be unit tested. */
@Immutable
data class AppInfo(
    val label: String,
    val packageName: String,
    val activityName: String,
    /** Times this app was opened from the launcher. */
    val launchCount: Int = 0,
) {
    /** Unique and stable: use it as the lazy-list key and for the icon cache. */
    val key: String get() = "$packageName/$activityName"
}

/**
 * Turns the raw launcher query into the list the launcher shows: drops this launcher itself,
 * duplicate activities and blank labels, attaches [launchCounts] (by [AppInfo.key]) and sorts
 * alphabetically.
 */
fun buildAppList(
    raw: List<AppInfo>,
    selfPackage: String,
    launchCounts: Map<String, Int> = emptyMap(),
    locale: Locale = SPANISH,
): List<AppInfo> = raw
    .asSequence()
    .filter { it.packageName != selfPackage }
    .map { it.copy(label = it.label.trim()) }
    .filter { it.label.isNotEmpty() }
    .distinctBy { it.key }
    .map { it.copy(launchCount = launchCounts[it.key] ?: 0) }
    .toList()
    .alphabetical(locale)

/** Sorted by label the way people read it in [locale]: accents and case ignored. */
fun List<AppInfo>.alphabetical(locale: Locale = SPANISH): List<AppInfo> {
    val collator = Collator.getInstance(locale).apply { strength = Collator.PRIMARY }
    return sortedWith { a, b ->
        val byLabel = collator.compare(a.label, b.label)
        if (byLabel != 0) byLabel else a.key.compareTo(b.key)
    }
}

/** Most launched first; ties (including never-launched apps) stay alphabetical. */
fun List<AppInfo>.mostUsed(locale: Locale = SPANISH): List<AppInfo> =
    alphabetical(locale).sortedByDescending { it.launchCount }

/** The explicit intent that opens [app] the way a launcher does. */
fun launchIntent(app: AppInfo): Intent = Intent(Intent.ACTION_MAIN)
    .addCategory(Intent.CATEGORY_LAUNCHER)
    .setComponent(ComponentName(app.packageName, app.activityName))
    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)

/**
 * The app's icon rendered at [size], or null while it loads or when the app has none.
 * Decoded off the main thread and kept in a small shared cache.
 */
@Composable
fun rememberAppIcon(app: AppInfo, size: Dp = 48.dp): ImageBitmap? {
    val context = LocalContext.current.applicationContext
    val px = with(LocalDensity.current) { size.roundToPx() }.coerceAtLeast(1)
    val cacheKey = "${app.key}@$px"
    return produceState(initialValue = iconCache.get(cacheKey), cacheKey) {
        if (value == null) {
            value = withContext(Dispatchers.IO) { loadIcon(context, app, px) }?.also { iconCache.put(cacheKey, it) }
        }
    }.value
}

// The watch has little RAM: a 96 px icon is about 37 kB, so 48 entries stay under 2 MB.
private val iconCache = LruCache<String, ImageBitmap>(48)

private fun loadIcon(context: Context, app: AppInfo, px: Int): ImageBitmap? = try {
    val drawable = context.packageManager.getActivityIcon(ComponentName(app.packageName, app.activityName))
    val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    drawable.setBounds(0, 0, px, px)
    drawable.draw(Canvas(bitmap))
    bitmap.asImageBitmap()
} catch (e: PackageManager.NameNotFoundException) {
    null
} catch (e: RuntimeException) {
    null
}

/** Reads the launchable activities and keeps the per-app launch counts in SharedPreferences. */
internal class AppSource(private val context: Context) {
    private val prefs = context.getSharedPreferences("launch_counts", Context.MODE_PRIVATE)

    fun load(): List<AppInfo> {
        val pm = context.packageManager
        val query = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val raw = pm.queryIntentActivities(query, PackageManager.MATCH_ALL).map {
            AppInfo(it.loadLabel(pm).toString(), it.activityInfo.packageName, it.activityInfo.name)
        }
        val counts = prefs.all.mapNotNull { (k, v) -> (v as? Int)?.let { k to it } }.toMap()
        return buildAppList(raw, selfPackage = context.packageName, launchCounts = counts)
    }

    /** Persists one more launch and returns the new count. */
    fun recordLaunch(app: AppInfo): Int {
        val count = prefs.getInt(app.key, 0) + 1
        prefs.edit().putInt(app.key, count).apply()
        return count
    }
}

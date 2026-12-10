package dev.caio.watchlauncher

import java.text.Collator
import java.util.Locale

/** One launchable activity, independent of Android types so it can be unit tested. */
data class AppEntry(
    val label: String,
    val packageName: String,
    val activityName: String,
)

/**
 * Turns the raw launcher query into the list the launcher shows:
 * drops this launcher itself, drops duplicate activities, drops blank labels,
 * and sorts by label the way people read it in [locale] (accents and case ignored).
 */
fun buildAppList(raw: List<AppEntry>, selfPackage: String, locale: Locale = Locale.getDefault()): List<AppEntry> {
    val collator = Collator.getInstance(locale).apply { strength = Collator.PRIMARY }
    return raw
        .asSequence()
        .filter { it.packageName != selfPackage }
        .map { it.copy(label = it.label.trim()) }
        .filter { it.label.isNotEmpty() }
        .distinctBy { it.packageName to it.activityName }
        .sortedWith { a, b ->
            val byLabel = collator.compare(a.label, b.label)
            if (byLabel != 0) byLabel else a.packageName.compareTo(b.packageName)
        }
        .toList()
}

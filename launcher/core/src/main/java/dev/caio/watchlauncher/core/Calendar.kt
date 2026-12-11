package dev.caio.watchlauncher.core

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.CalendarContract
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.ZonedDateTime

/**
 * Merges the events read from several providers into the agenda the launcher shows: only what
 * overlaps `now .. now + horizon`, without the duplicates two providers report for the same
 * event, sorted by start (all-day events after timed ones that start at the same instant).
 */
fun mergeEvents(
    sources: List<List<CalendarEvent>>,
    now: ZonedDateTime,
    horizon: Duration = Duration.ofHours(24),
): List<CalendarEvent> {
    val until = now.plus(horizon)
    return sources.asSequence().flatten()
        .filter { it.end.isAfter(now) && it.start.isBefore(until) }
        .distinctBy { Triple(it.title.trim().lowercase(), it.start.toInstant(), it.allDay) }
        .sortedWith(compareBy<CalendarEvent> { it.start.toInstant() }.thenBy { it.allDay }.thenBy { it.title })
        .toList()
}

/** The timed event to show as "next": the one going on now, else the first to start. Null if none. */
fun List<CalendarEvent>.nextTimed(now: ZonedDateTime): CalendarEvent? =
    filter { !it.allDay && it.end.isAfter(now) }.minByOrNull { it.start.toInstant() }

/**
 * Reads calendar instances from the phone-synced providers: the standard CalendarContract and,
 * where it exists, the Wear OS wearable calendar provider.
 */
internal class CalendarSource(private val context: Context) {

    fun hasPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED

    /** Null without permission or when no provider answered. */
    fun next24h(now: ZonedDateTime): List<CalendarEvent>? {
        if (!hasPermission()) return null
        val begin = now.toInstant().toEpochMilli()
        val end = begin + Duration.ofHours(24).toMillis()
        val lists = listOf(CalendarContract.Instances.CONTENT_URI, WEARABLE_INSTANCES_URI)
            .mapNotNull { query(it, begin, end, now.zone) }
        if (lists.isEmpty()) return null
        return mergeEvents(lists, now)
    }

    private fun query(base: Uri, begin: Long, end: Long, zone: ZoneId): List<CalendarEvent>? = try {
        val uri = ContentUris.appendId(ContentUris.appendId(base.buildUpon(), begin), end).build()
        context.contentResolver.query(uri, PROJECTION, null, null, null)?.use { c ->
            val out = ArrayList<CalendarEvent>(c.count)
            while (c.moveToNext()) {
                val allDay = c.getInt(3) != 0
                out += CalendarEvent(
                    title = c.getString(0)?.trim().takeUnless { it.isNullOrEmpty() }
                        ?: context.getString(R.string.core_event_untitled),
                    start = toZoned(c.getLong(1), allDay, zone),
                    end = toZoned(c.getLong(2), allDay, zone),
                    allDay = allDay,
                    location = c.getString(4)?.trim().takeUnless { it.isNullOrEmpty() },
                )
            }
            out
        }
    } catch (e: SecurityException) {
        null
    } catch (e: RuntimeException) {
        // A provider that is missing or broken on this port must not take the home screen down.
        null
    }

    // All-day instances are stored as UTC midnights; show them as local midnights of the same date.
    private fun toZoned(millis: Long, allDay: Boolean, zone: ZoneId): ZonedDateTime {
        val instant = Instant.ofEpochMilli(millis)
        return if (allDay) instant.atZone(ZoneOffset.UTC).toLocalDate().atStartOfDay(zone) else instant.atZone(zone)
    }

    private companion object {
        val WEARABLE_INSTANCES_URI: Uri =
            Uri.parse("content://com.google.android.wearable.provider.calendar/instances/when")
        val PROJECTION = arrayOf(
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.EVENT_LOCATION,
        )
    }
}

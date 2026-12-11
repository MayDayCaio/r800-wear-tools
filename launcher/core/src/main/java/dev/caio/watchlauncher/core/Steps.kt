package dev.caio.watchlauncher.core

/**
 * What must be remembered between readings of the step counter, which only counts since boot.
 * [total] is the running count of [epochDay] up to the reading [lastCounter], or null while that
 * day cannot be known. [bootId] names the boot the reading came from (0 = the system gave none),
 * so a restart is recognised even after the new counter has passed the old reading.
 *
 * The total itself is saved, not a baseline to subtract: after a restart the counter starts again
 * at 0 and the day goes on from the saved total.
 */
data class StepMemory(val epochDay: Long, val total: Long?, val lastCounter: Long, val bootId: Long = 0)

data class StepReading(val memory: StepMemory, val steps: Int?)

/**
 * Turns a cumulative-since-boot [counter] into steps walked today, or null when that cannot be known.
 *
 * - Same day, same boot: the steps since the last reading are added to the day's total.
 * - Same day, restarted in between (another [bootId], or the counter went backwards): everything
 *   counted since that boot was walked today and is added to the total already saved.
 * - A day that started unknown stays unknown until midnight, also across a restart: the steps
 *   since boot alone would be a wrong, small number.
 * - First reading of a day, booted today: the counter itself is today's steps.
 * - First reading of a day, same boot as yesterday's last reading: that reading is taken as the
 *   start of today (steps between that last look and midnight count as today's; the launcher is
 *   looked at often, so this is small).
 * - First reading ever, a gap of days, or a restart before midnight: unknown until the next day.
 */
fun stepsToday(prev: StepMemory?, counter: Long, today: Long, bootedToday: Boolean, bootId: Long = 0): StepReading {
    val restarted = prev != null && (counter < prev.lastCounter || (bootId != 0L && prev.bootId != 0L && bootId != prev.bootId))
    val total: Long? = when {
        prev != null && prev.epochDay == today -> when {
            prev.total == null -> null
            restarted -> prev.total + counter
            else -> prev.total + (counter - prev.lastCounter)
        }
        bootedToday -> counter
        prev != null && prev.epochDay == today - 1 && !restarted -> counter - prev.lastCounter
        else -> null
    }
    val memory = StepMemory(today, total?.coerceAtLeast(0), counter, bootId)
    return StepReading(memory, memory.total?.coerceAtMost(Int.MAX_VALUE.toLong())?.toInt())
}

/** The day's total from the shape saved before the running total existed (baseline + known flag). */
fun legacyStepTotal(baseline: Long, lastCounter: Long, known: Boolean): Long? =
    if (known) (lastCounter - baseline).coerceAtLeast(0) else null

/** Battery percent from the raw ACTION_BATTERY_CHANGED extras; null when the system sent no level. */
fun batteryFrom(level: Int, scale: Int, plugged: Int): Battery? {
    if (level < 0 || scale <= 0) return null
    return Battery(level = (level * 100 / scale).coerceIn(0, 100), charging = plugged != 0)
}

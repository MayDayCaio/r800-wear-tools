package dev.caio.watchlauncher.core

/**
 * What must be remembered between readings of the step counter, which only counts since boot.
 * [baseline] is the counter value at the start of [epochDay]; [known] says whether that start is trusted.
 */
data class StepMemory(val epochDay: Long, val baseline: Long, val lastCounter: Long, val known: Boolean)

data class StepReading(val memory: StepMemory, val steps: Int?)

/**
 * Turns a cumulative-since-boot [counter] into steps walked today, or null when that cannot be known.
 *
 * - Booted today: the counter itself is today's steps.
 * - Last reading was yesterday: its counter is taken as today's start (steps between that last look
 *   and midnight are counted as today's; the launcher is looked at often, so this is small).
 * - First reading ever, or after a gap of days: unknown until the next day, rather than a wrong number.
 * - Counter went backwards the same day (reboot): the steps already counted today are carried over.
 */
fun stepsToday(prev: StepMemory?, counter: Long, today: Long, bootedToday: Boolean): StepReading {
    val memory = when {
        prev != null && prev.epochDay == today -> when {
            counter < prev.lastCounter ->
                if (prev.known) prev.copy(baseline = -(prev.lastCounter - prev.baseline), lastCounter = counter)
                else StepMemory(today, baseline = counter, lastCounter = counter, known = false)
            prev.known -> prev.copy(lastCounter = counter)
            bootedToday -> StepMemory(today, baseline = 0, lastCounter = counter, known = true)
            else -> prev.copy(lastCounter = counter)
        }
        bootedToday -> StepMemory(today, baseline = 0, lastCounter = counter, known = true)
        prev != null && prev.epochDay == today - 1 && counter >= prev.lastCounter ->
            StepMemory(today, baseline = prev.lastCounter, lastCounter = counter, known = true)
        else -> StepMemory(today, baseline = counter, lastCounter = counter, known = false)
    }
    val steps = if (memory.known) (counter - memory.baseline).coerceIn(0, Int.MAX_VALUE.toLong()).toInt() else null
    return StepReading(memory, steps)
}

/** Battery percent from the raw ACTION_BATTERY_CHANGED extras; null when the system sent no level. */
fun batteryFrom(level: Int, scale: Int, plugged: Int): Battery? {
    if (level < 0 || scale <= 0) return null
    return Battery(level = (level * 100 / scale).coerceIn(0, 100), charging = plugged != 0)
}

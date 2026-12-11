package dev.caio.watchlauncher.core

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import android.os.SystemClock
import android.provider.Settings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.android.awaitFrame
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Owns every data source and publishes one [LauncherState].
 *
 * It only works while the home is visible and not in ambient mode:
 * - the time moves on each minute boundary;
 * - battery and steps arrive by system callbacks;
 * - apps, calendar, network, root lock and weather are read when the home shows and then every
 *   [SLOW_REFRESH_MILLIS] (weather additionally keeps its own 30 minute budget);
 * - the Claude sessions are read from the companion app when the home shows, whenever its
 *   provider says they changed, and every [CLAUDE_REFRESH_MILLIS] in case it did not say.
 * While stopped or ambient nothing runs: no timers, no receivers, no sensor listener. The one
 * exception: an ambient minute tick re-reads the Claude sessions while one is busy or asking.
 *
 * Create one per process with the application context and drive it from the activity lifecycle.
 * All functions must be called on the main thread.
 */
class LauncherRepository(context: Context) {
    private val context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // Lazy: creating the repository must cost nothing before the first frame. Each source (and the
    // preference files behind some of them) is first touched when it is first read.
    private val apps by lazy { AppSource(this.context) }
    private val calendar by lazy { CalendarSource(this.context) }
    private val weather by lazy { WeatherSource(this.context) }
    private val tech by lazy { TechSource() }
    private val claude by lazy { ClaudeSource(this.context) }
    /** Conflated: any number of change notices while a read is running ask for one more read. */
    private val claudeChanged = Channel<Unit>(Channel.CONFLATED)
    private val stepPrefs by lazy { this.context.getSharedPreferences("steps", Context.MODE_PRIVATE) }
    private val sensorManager by lazy { this.context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager }

    /** Counts restarts of the watch; 0 when the system does not say. Tells a restart from a day that goes on. */
    private val bootId: Long by lazy {
        runCatching { Settings.Global.getInt(this.context.contentResolver, Settings.Global.BOOT_COUNT, 0).toLong() }.getOrDefault(0L)
    }

    private val _state = MutableStateFlow(withClock(LauncherState(now = ZonedDateTime.now()), ZonedDateTime.now()))

    /** The current snapshot. It stops changing while the home is stopped or ambient. */
    val state: StateFlow<LauncherState> = _state.asStateFlow()

    private var started = false
    private var ambient = false
    private var activeJob: Job? = null
    private var stepListening = false
    private var firstFrameOut = false
    private val stepDispatcher = Dispatchers.IO.limitedParallelism(1)

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) = onBattery(intent)
    }

    private val stepListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) = onStepCounter(event.values[0].toLong())
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    /** Call from `onResume`. Starts the sources, or just re-reads the app list if already running. */
    fun start() {
        started = true
        if (activeJob != null) scope.launch { refreshApps() } else applyActive()
    }

    /** Call from `onStop`. Everything goes quiet. */
    fun stop() {
        started = false
        applyActive()
    }

    /** Call when the screen enters or leaves ambient mode. Ambient pauses every source. */
    fun setAmbient(ambient: Boolean) {
        this.ambient = ambient
        _state.update { withClock(it, ZonedDateTime.now()).copy(ambient = ambient) }
        applyActive()
    }

    /**
     * Call on each ambient update (about once a minute) so the clock keeps moving in ambient.
     * While a Claude session is busy or asking it also re-reads the companion once, so a
     * request answered on the Mac does not stay on the dim screen.
     */
    fun onAmbientTick() {
        _state.update { withClock(it, ZonedDateTime.now()) }
        if (!started || !_state.value.mascotMood.staleInAmbient) return
        scope.launch {
            val read = withContext(Dispatchers.IO) { claude.read() }
            _state.update { it.withClaude(read, Instant.now()) }
        }
    }

    /** Re-reads every source now, e.g. after a permission was granted. No-op while not visible. */
    fun refresh() {
        if (activeJob == null) return
        listenToSteps()
        scope.launch { refreshSlow() }
    }

    /** Counts one launch of [app] and updates the list. */
    fun recordLaunch(app: AppInfo) {
        val count = apps.recordLaunch(app)
        _state.update { s -> s.copy(apps = s.apps.map { if (it.key == app.key) it.copy(launchCount = count) else it }) }
    }

    /** Call when Home is pressed while the launcher is already showing. */
    fun onHomePressed() {
        _state.update { it.copy(homePresses = it.homePresses + 1) }
    }

    private fun applyActive() {
        val shouldRun = started && !ambient
        if (shouldRun && activeJob == null) activate() else if (!shouldRun && activeJob != null) deactivate()
    }

    private fun activate() {
        _state.update { withClock(it, ZonedDateTime.now()) }
        activeJob = scope.launch {
            // The very first time, let the first frame out before talking to the system: the
            // receiver, the sensor and the permission checks are binder calls on the main thread.
            if (!firstFrameOut) {
                withTimeoutOrNull(FIRST_FRAME_WAIT_MILLIS) {
                    awaitFrame() // the frame that composes and draws the home
                    awaitFrame() // the one after it
                }
                firstFrameOut = true
            }
            context.registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let(::onBattery)
            listenToSteps()
            launch {
                while (true) {
                    // Sleep to just past the next minute boundary.
                    delay(60_000 - System.currentTimeMillis() % 60_000 + 20)
                    _state.update { withClock(it, ZonedDateTime.now()) }
                }
            }
            launch {
                while (true) {
                    refreshSlow()
                    delay(SLOW_REFRESH_MILLIS)
                }
            }
            launch { followClaude() }
        }
    }

    private fun deactivate() {
        activeJob?.cancel()
        activeJob = null
        runCatching { context.unregisterReceiver(batteryReceiver) }
        claude.stopObserving()
        if (stepListening) {
            sensorManager?.unregisterListener(stepListener)
            stepListening = false
        }
    }

    private fun withClock(state: LauncherState, now: ZonedDateTime): LauncherState {
        val sameDay = state.daylight != null && state.now.toLocalDate() == now.toLocalDate()
        return state.copy(
            now = now,
            daylight = if (sameDay) state.daylight else Astro.daylight(now.toLocalDate(), now.zone),
        )
    }

    private suspend fun refreshSlow() {
        val permissions = Permissions(calendar = calendar.hasPermission(), activity = hasActivityPermission())
        _state.update { it.copy(permissions = permissions, steps = if (permissions.activity) it.steps else null) }
        scope.launch { refreshApps() }
        scope.launch {
            val now = ZonedDateTime.now()
            val events = withContext(Dispatchers.IO) { calendar.next24h(now) }
            _state.update { it.copy(events = events) }
        }
        scope.launch {
            val read = withContext(Dispatchers.IO) { tech.read() }
            _state.update { it.copy(tech = read) }
        }
        val nowMillis = System.currentTimeMillis()
        _state.update { it.copy(weather = weather.cachedOffMain(nowMillis)) }
        val fresh = withContext(Dispatchers.IO) { weather.refresh(nowMillis) }
        _state.update { it.copy(weather = fresh) }
    }

    /**
     * One reader, so queries never overlap: read, then wait for the provider's change notice or
     * for the fallback period, whichever comes first. The observer is retried on every round
     * because the companion may be installed (or its permission granted) later.
     */
    private suspend fun followClaude() {
        while (true) {
            if (!claude.observing) claude.observe { claudeChanged.trySend(Unit) }
            val read = withContext(Dispatchers.IO) { claude.read() }
            val at = Instant.now()
            _state.update { it.withClaude(read, at) }
            withTimeoutOrNull(CLAUDE_REFRESH_MILLIS) { claudeChanged.receive() }
        }
    }

    private suspend fun WeatherSource.cachedOffMain(now: Long): Weather? = withContext(Dispatchers.IO) { cached(now) }

    private suspend fun refreshApps() {
        val list = withContext(Dispatchers.IO) { apps.load() }
        _state.update { it.copy(apps = list) }
    }

    private fun onBattery(intent: Intent) {
        val battery = batteryFrom(
            level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1),
            scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1),
            plugged = intent.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0),
        )
        _state.update { it.copy(battery = battery) }
    }

    private fun hasActivityPermission(): Boolean =
        context.checkSelfPermission(Manifest.permission.ACTIVITY_RECOGNITION) == PackageManager.PERMISSION_GRANTED

    private fun listenToSteps() {
        if (stepListening || !hasActivityPermission()) return
        val manager = sensorManager ?: return
        val sensor = manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return
        stepListening = manager.registerListener(stepListener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
    }

    /** Readings are handled one at a time, in order, off the main thread: they read and write a preference file. */
    private fun onStepCounter(counter: Long) {
        scope.launch {
            val steps = withContext(stepDispatcher) { countSteps(counter) }
            _state.update { it.copy(steps = steps) }
        }
    }

    private fun countSteps(counter: Long): Int? {
        val now = ZonedDateTime.now()
        val today = now.toLocalDate()
        val bootMillis = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        val bootedToday = bootMillis >= today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val reading = stepsToday(readStepMemory(), counter, today.toEpochDay(), bootedToday, bootId)
        val m = reading.memory
        // The running total is written on every reading, so a restart continues from it.
        stepPrefs.edit()
            .putLong("day", m.epochDay).putLong("last", m.lastCounter).putLong("boot", m.bootId)
            .apply { if (m.total != null) putLong("total", m.total) else remove("total") }
            .remove("baseline").remove("known")
            .apply()
        return reading.steps
    }

    private fun readStepMemory(): StepMemory? {
        if (!stepPrefs.contains("day")) return null
        val last = stepPrefs.getLong("last", 0)
        val total = when {
            stepPrefs.contains("total") -> stepPrefs.getLong("total", 0)
            // Saved by a version that kept a baseline instead of the total.
            stepPrefs.contains("known") -> legacyStepTotal(stepPrefs.getLong("baseline", 0), last, stepPrefs.getBoolean("known", false))
            else -> null
        }
        return StepMemory(epochDay = stepPrefs.getLong("day", 0), total = total, lastCounter = last, bootId = stepPrefs.getLong("boot", 0))
    }

    companion object {
        /** How often the slow sources are re-read while the home stays on screen. */
        const val SLOW_REFRESH_MILLIS = 5 * 60_000L

        /** How often the Claude sessions are re-read when the companion's provider sends no change notice. */
        const val CLAUDE_REFRESH_MILLIS = 60_000L

        /** Longest the sources wait for the first frame before starting anyway. */
        private const val FIRST_FRAME_WAIT_MILLIS = 3_000L
    }
}

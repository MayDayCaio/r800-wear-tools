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
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Owns every data source and publishes one [LauncherState].
 *
 * It only works while the home is visible and not in ambient mode:
 * - the time moves on each minute boundary;
 * - battery and steps arrive by system callbacks;
 * - apps, calendar, network, root lock and weather are read when the home shows and then every
 *   [SLOW_REFRESH_MILLIS] (weather additionally keeps its own 30 minute budget).
 * While stopped or ambient nothing runs: no timers, no receivers, no sensor listener.
 *
 * Create one per process with the application context and drive it from the activity lifecycle.
 * All functions must be called on the main thread.
 */
class LauncherRepository(context: Context) {
    private val context = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val apps = AppSource(this.context)
    private val calendar = CalendarSource(this.context)
    private val weather = WeatherSource(this.context)
    private val tech = TechSource()
    private val stepPrefs = this.context.getSharedPreferences("steps", Context.MODE_PRIVATE)
    private val sensorManager = this.context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager

    private val _state = MutableStateFlow(withClock(LauncherState(now = ZonedDateTime.now()), ZonedDateTime.now()))

    /** The current snapshot. It stops changing while the home is stopped or ambient. */
    val state: StateFlow<LauncherState> = _state.asStateFlow()

    private var started = false
    private var ambient = false
    private var activeJob: Job? = null
    private var stepListening = false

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

    /** Call on each ambient update (about once a minute) so the clock keeps moving in ambient. */
    fun onAmbientTick() {
        _state.update { withClock(it, ZonedDateTime.now()) }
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
        context.registerReceiver(batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))?.let(::onBattery)
        listenToSteps()
        activeJob = scope.launch {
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
        }
    }

    private fun deactivate() {
        activeJob?.cancel()
        activeJob = null
        runCatching { context.unregisterReceiver(batteryReceiver) }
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
        val sensor = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return
        stepListening = sensorManager.registerListener(stepListener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
    }

    private fun onStepCounter(counter: Long) {
        val now = ZonedDateTime.now()
        val today = now.toLocalDate()
        val bootMillis = System.currentTimeMillis() - SystemClock.elapsedRealtime()
        val bootedToday = bootMillis >= today.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val reading = stepsToday(readStepMemory(), counter, today.toEpochDay(), bootedToday)
        val m = reading.memory
        stepPrefs.edit()
            .putLong("day", m.epochDay).putLong("baseline", m.baseline)
            .putLong("last", m.lastCounter).putBoolean("known", m.known)
            .apply()
        _state.update { it.copy(steps = reading.steps) }
    }

    private fun readStepMemory(): StepMemory? {
        if (!stepPrefs.contains("day")) return null
        return StepMemory(
            epochDay = stepPrefs.getLong("day", 0),
            baseline = stepPrefs.getLong("baseline", 0),
            lastCounter = stepPrefs.getLong("last", 0),
            known = stepPrefs.getBoolean("known", false),
        )
    }

    companion object {
        /** How often the slow sources are re-read while the home stays on screen. */
        const val SLOW_REFRESH_MILLIS = 5 * 60_000L
    }
}

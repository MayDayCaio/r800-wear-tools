package dev.caio.watchlauncher

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.wear.ambient.AmbientLifecycleObserver
import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherRepository
import dev.caio.watchlauncher.core.LauncherTheme
import dev.caio.watchlauncher.core.LauncherType
import dev.caio.watchlauncher.core.launchIntent

/**
 * The HOME activity: hosts the chosen home style, the style switcher over it, and the
 * permission flow. All data comes from [LauncherRepository]; all drawing is done by the styles.
 */
class MainActivity : ComponentActivity() {

    private lateinit var repository: LauncherRepository
    private lateinit var prefs: LauncherPrefs
    private val styleKey = mutableStateOf<String?>(null)
    private val switcherOpen = mutableStateOf(false)

    // A denial is fine: the sources stay null and the styles draw their empty states.
    private val permissionRequest =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { repository.refresh() }

    // Always-on: the styles draw their sparse ambient screen, the sources pause, and the system
    // wakes us about once a minute to move the clock.
    private val ambientCallback = object : AmbientLifecycleObserver.AmbientLifecycleCallback {
        override fun onEnterAmbient(ambientDetails: AmbientLifecycleObserver.AmbientDetails) {
            switcherOpen.value = false
            repository.setAmbient(true)
        }
        override fun onUpdateAmbient() = repository.onAmbientTick()
        override fun onExitAmbient() = repository.setAmbient(false)
    }

    private val actions = object : LauncherActions {
        override fun launch(app: AppInfo) = this@MainActivity.launch(app)
        override fun openStyleSwitcher() { switcherOpen.value = true }
        override fun requestPermissions() = this@MainActivity.requestMissingPermissions()
        override fun refresh() = repository.refresh()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Parse the font files while the first composition is being built, not in the middle of it.
        Thread({ LauncherType.warmUp(applicationContext) }, "font-warm-up").start()
        repository = LauncherRepository(applicationContext)
        prefs = LauncherPrefs(this)
        styleKey.value = prefs.styleKey
        observeAmbient()

        // A home screen has nowhere to go back to; back only closes the switcher.
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() { switcherOpen.value = false }
        })

        setContent {
            LauncherTheme {
                val state by repository.state.collectAsState()
                val style = StyleRegistry.resolve(styleKey.value)
                val view = LocalView.current
                Box(Modifier.fillMaxSize().background(LauncherColors.Black)) {
                    if (switcherOpen.value) {
                        StyleSwitcher(
                            styles = StyleRegistry.styles,
                            currentKey = style.key,
                            permissions = state.permissions,
                            onPick = { picked ->
                                prefs.styleKey = picked.key
                                styleKey.value = picked.key
                                switcherOpen.value = false
                            },
                            onRequestPermissions = ::requestMissingPermissions,
                        )
                    } else {
                        Box(
                            Modifier.fillMaxSize().onLongPressAnywhere {
                                view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                                switcherOpen.value = true
                            },
                        ) {
                            // key: switching style must not carry one style's remembered state into another.
                            key(style.key) { style.Content(state, actions, Modifier.fillMaxSize()) }
                        }
                    }
                }
            }
        }

        // Ask once, on the very first run; afterwards only when the user asks from a style or the switcher.
        if (!prefs.permissionsAsked) {
            prefs.permissionsAsked = true
            requestMissingPermissions()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // Pressing Home while already home returns to the style's main view.
        switcherOpen.value = false
        repository.onHomePressed()
    }

    override fun onResume() {
        super.onResume()
        // Re-reads the app list every time the home shows, so installs and removals appear.
        repository.start()
    }

    override fun onStop() {
        super.onStop()
        repository.stop()
    }

    /**
     * Ambient support comes from the wearable shared library of the system image. This watch runs
     * an unofficial port, so a missing or odd library must never take the home screen down with
     * it: any failure just leaves the launcher without an always-on screen.
     */
    private fun observeAmbient() {
        val observer = try {
            AmbientLifecycleObserver(this, ambientCallback)
        } catch (e: LinkageError) {
            return
        } catch (e: RuntimeException) {
            return
        }
        lifecycle.addObserver(GuardedLifecycleObserver(observer))
    }

    private fun requestMissingPermissions() {
        val missing = PERMISSIONS.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) permissionRequest.launch(missing.toTypedArray())
    }

    private fun launch(app: AppInfo) {
        try {
            startActivity(launchIntent(app))
            repository.recordLaunch(app)
        } catch (e: Exception) {
            // Uninstalled or disabled since the list was read.
            Toast.makeText(this, getString(R.string.launch_failed, app.label), Toast.LENGTH_SHORT).show()
            repository.refresh()
        }
    }

    private companion object {
        val PERMISSIONS = listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.ACTIVITY_RECOGNITION)
    }
}

/** Forwards the lifecycle to [inner] until it fails once; from then on it is left alone. */
private class GuardedLifecycleObserver(private val inner: DefaultLifecycleObserver) : DefaultLifecycleObserver {
    private var broken = false

    private inline fun guarded(call: () -> Unit) {
        if (broken) return
        try {
            call()
        } catch (e: LinkageError) {
            broken = true
        } catch (e: RuntimeException) {
            broken = true
        }
    }

    override fun onCreate(owner: LifecycleOwner) = guarded { inner.onCreate(owner) }
    override fun onStart(owner: LifecycleOwner) = guarded { inner.onStart(owner) }
    override fun onResume(owner: LifecycleOwner) = guarded { inner.onResume(owner) }
    override fun onPause(owner: LifecycleOwner) = guarded { inner.onPause(owner) }
    override fun onStop(owner: LifecycleOwner) = guarded { inner.onStop(owner) }
    override fun onDestroy(owner: LifecycleOwner) = guarded { inner.onDestroy(owner) }
}

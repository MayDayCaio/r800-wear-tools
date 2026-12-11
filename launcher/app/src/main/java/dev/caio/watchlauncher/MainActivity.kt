package dev.caio.watchlauncher

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.system.ErrnoException
import android.system.Os
import android.util.Log
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalView
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.wear.ambient.AmbientLifecycleObserver
import dev.caio.watchlauncher.core.AppInfo
import dev.caio.watchlauncher.core.LauncherActions
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherRepository
import dev.caio.watchlauncher.core.LauncherTheme
import dev.caio.watchlauncher.core.LauncherType
import dev.caio.watchlauncher.core.LocalMascotChoice
import dev.caio.watchlauncher.core.MASCOT_PACKS_FOLDER
import dev.caio.watchlauncher.core.MASCOT_TIC
import dev.caio.watchlauncher.core.MascotChoice
import dev.caio.watchlauncher.core.MascotPackInfo
import dev.caio.watchlauncher.core.MascotPackStore
import dev.caio.watchlauncher.core.nextMascotChoice
import dev.caio.watchlauncher.core.resolveMascotChoice
import dev.caio.watchlauncher.core.launchIntent
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

/**
 * The HOME activity: hosts the chosen home style, the style switcher over it, and the
 * permission flow. All data comes from [LauncherRepository]; all drawing is done by the styles.
 */
class MainActivity : ComponentActivity() {

    private lateinit var repository: LauncherRepository
    private lateinit var prefs: LauncherPrefs
    private val styleKey = mutableStateOf<String?>(null)
    private val switcherOpen = mutableStateOf(false)

    // Custom mascot packs: the saved choice, and the packs on the watch (null until the first scan).
    // One store for the activity's life (its cache and its log-once memory), made by the first scan.
    private val mascotStore = mutableStateOf<MascotPackStore?>(null)
    private val scanLock = Mutex()
    private val mascotKey = mutableStateOf<String?>(null)
    private val mascotPacks = mutableStateOf<List<MascotPackInfo>?>(null)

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
        mascotKey.value = prefs.mascot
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
                // The owner may have pushed or removed packs: look again each time the switcher opens.
                LaunchedEffect(switcherOpen.value) { if (switcherOpen.value) scanMascots() }
                val store = mascotStore.value
                val packs = mascotPacks.value
                val saved = mascotKey.value
                val mascot = remember(store, packs, saved) { mascotChoice(store, packs, saved) }
                CompositionLocalProvider(LocalMascotChoice provides mascot) {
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
                                mascot = mascotEntry(saved, packs.orEmpty()),
                                onNextMascot = {
                                    val next = nextMascotChoice(mascotKey.value, mascotPacks.value.orEmpty())
                                    prefs.mascot = next
                                    mascotKey.value = next
                                },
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
        // And the mascot packs (names and pack.json only): one pushed, changed or deleted with adb
        // shows, or falls back to Tic, as soon as the watch face comes back. The first resume is
        // the first scan.
        scanMascots()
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

    /**
     * Finds the mascot packs off the main thread. The external files dir is resolved here too:
     * getExternalFilesDir creates the app's folder (on API 30 only the system may), which is
     * disk work. A failure leaves the list empty: the styles draw Tic. Scans never overlap (a
     * resume and the switcher opening may ask at once): the lock makes the second wait, so the
     * store is made once and the later scan's list is the one kept.
     */
    private fun scanMascots() {
        lifecycleScope.launch {
            scanLock.withLock {
                val current = mascotStore.value
                val (store, packs) = withContext(Dispatchers.IO) {
                    val store = current ?: MascotPackStore(mascotFolder())
                    store to store.scan()
                }
                mascotStore.value = store
                mascotPacks.value = packs
            }
        }
    }

    private fun mascotFolder(): File? = try {
        getExternalFilesDir(null)?.let { files ->
            File(files, MASCOT_PACKS_FOLDER).also {
                it.mkdirs()
                // The system makes files/ 0700, which shuts adb's shell out even though it shares
                // the folder's group; give that group access so packs can be copied in.
                openToGroup(files)
                openToGroup(it)
            }
        }
    } catch (e: SecurityException) {
        null
    }

    private fun openToGroup(dir: File) {
        try {
            Os.chmod(dir.path, GROUP_SHARED_DIR)
        } catch (e: ErrnoException) {
            Log.w("MascotPacks", "cannot open ${dir.name} to its group: ${e.message}")
        }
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

/** What the styles draw for the saved choice [saved]: Tic, a pack, or nothing yet while the first scan runs. */
internal fun mascotChoice(store: MascotPackStore?, packs: List<MascotPackInfo>?, saved: String?): MascotChoice = when {
    saved == null || saved == MASCOT_TIC -> MascotChoice.Tic
    store == null || packs == null -> MascotChoice.Pending
    else -> resolveMascotChoice(saved, packs)?.let { MascotChoice.Pack(store.source(it)) } ?: MascotChoice.Tic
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

/** rwxrws---: owner and group may enter and write; new entries keep the folder's group. */
private val GROUP_SHARED_DIR = "2770".toInt(8)

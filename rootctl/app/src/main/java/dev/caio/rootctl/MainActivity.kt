package dev.caio.rootctl

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.TimeText
import java.net.Inet4Address
import java.net.NetworkInterface
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { RootScreen() } }
    }
}

/** wlan0 IPv4 without root; null when wifi is down. */
fun wlanIpv4(): String? = try {
    NetworkInterface.getByName("wlan0")?.inetAddresses?.toList()
        ?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
} catch (e: Exception) {
    null
}

private data class UiState(
    val shellOk: Boolean = false,
    val ip: String? = null,
    val trusted: List<String> = emptyList(),
    val busy: Boolean = false,
    val error: String? = null,
)

@Composable
private fun RootScreen() {
    val scope = rememberCoroutineScope()
    var ui by mutableStateOf(UiState())
    var locked by mutableStateOf(false)
    val errorShell = stringResource(R.string.error_shell)
    val errorApply = stringResource(R.string.error_apply)

    suspend fun refresh() {
        ui = ui.copy(busy = true, error = null)
        val (ok, actual, trusted) = withContext(Dispatchers.IO) {
            val ok = RootShell().isAvailable()
            // The stored choice wins: if the user locked and the rules are missing
            // (e.g. right after a reboot, before the boot worker ran), apply them now.
            val lock = NetworkLock()
            val actual = if (ok) try {
                // One script, so an unlock from the Mac in between is not reverted.
                try { lock.applyIfWanted() } catch (e: Exception) { /* the read below shows the real state */ }
                lock.isLocked()
            } catch (e: Exception) { null } else null
            val trusted = if (ok) try { lock.trusted() } catch (e: Exception) { emptyList() } else emptyList()
            Triple(ok, actual, trusted)
        }
        if (actual != null) locked = actual
        ui = UiState(shellOk = ok, ip = wlanIpv4(), trusted = trusted, error = if (ok) null else errorShell)
    }

    LaunchedEffect(Unit) { refresh() }

    val listState = rememberTransformingLazyColumnState()
    AppScaffold(timeText = { TimeText() }) {
        ScreenScaffold(scrollState = listState) { padding ->
            TransformingLazyColumn(
                state = listState,
                contentPadding = padding,
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                item { ListHeader { Text(stringResource(R.string.title)) } }
                item {
                    val state = stringResource(if (ui.shellOk) R.string.shell_available else R.string.shell_unavailable)
                    Text("${stringResource(R.string.shell_label)}: $state")
                }
                item {
                    val ip = ui.ip
                    Text(if (ip == null) stringResource(R.string.no_wifi) else "$ip:23\n$ip:5555 ${stringResource(R.string.adb_suffix)}")
                }
                item {
                    SwitchButton(
                        checked = !locked,
                        enabled = ui.shellOk && !ui.busy,
                        onCheckedChange = { open ->
                            scope.launch {
                                ui = ui.copy(busy = true, error = null)
                                val failed = withContext(Dispatchers.IO) {
                                    try {
                                        val lock = NetworkLock()
                                        if (open) lock.unlock() else lock.lock()
                                        false
                                    } catch (e: Exception) { true }
                                }
                                if (!failed) locked = !open
                                ui = ui.copy(busy = false, error = if (failed) errorApply else null)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.toggle_label)) },
                        secondaryLabel = { Text(stringResource(if (locked) R.string.toggle_locked else R.string.toggle_open)) },
                    )
                }
                if (locked && ui.trusted.isNotEmpty()) {
                    item { Text("${stringResource(R.string.trusted_label)}: ${ui.trusted.joinToString()}") }
                }
                ui.error?.let { msg -> item { Text(msg) } }
                item {
                    Button(
                        onClick = { scope.launch { refresh() } },
                        enabled = !ui.busy,
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.refresh)) },
                    )
                }
            }
        }
    }
}

package dev.caio.watchlauncher

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.ScalingLazyColumn
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberScalingLazyListState
import androidx.wear.compose.material3.Text
import dev.caio.watchlauncher.core.HomeStyle
import dev.caio.watchlauncher.core.LauncherColors
import dev.caio.watchlauncher.core.LauncherType
import dev.caio.watchlauncher.core.Permissions

/**
 * Full-screen list of the home styles. The bezel scrolls it, a tap picks a style.
 * While a permission is missing it ends with a row that asks for it again.
 */
@Composable
fun StyleSwitcher(
    styles: List<HomeStyle>,
    currentKey: String,
    permissions: Permissions,
    onPick: (HomeStyle) -> Unit,
    onRequestPermissions: () -> Unit,
    modifier: Modifier = Modifier,
) {
    // Item 0 is the title, so the current style sits one further down.
    val current = styles.indexOfFirst { it.key == currentKey }.coerceAtLeast(0)
    val listState = rememberScalingLazyListState(initialCenterItemIndex = current + 1)
    ScalingLazyColumn(
        state = listState,
        modifier = modifier.fillMaxSize().background(LauncherColors.Black),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        item(key = "title") {
            Text(stringResource(R.string.switcher_title), style = LauncherType.Label, color = LauncherColors.ChalkDim)
        }
        items(styles, key = { it.key }) { style ->
            val selected = style.key == currentKey
            SwitcherRow(
                title = stringResource(style.nameRes),
                hint = if (selected) stringResource(R.string.switcher_current) else null,
                color = if (selected) LauncherColors.Amber else LauncherColors.Chalk,
                onClick = { onPick(style) },
            )
        }
        if (!permissions.allGranted) {
            item(key = "permissions") {
                SwitcherRow(
                    title = stringResource(R.string.switcher_permissions),
                    hint = stringResource(R.string.switcher_permissions_hint),
                    color = LauncherColors.Chalk,
                    onClick = onRequestPermissions,
                )
            }
        }
    }
}

@Composable
private fun SwitcherRow(title: String, hint: String?, color: Color, onClick: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(title, style = LauncherType.Title, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
        if (hint != null) {
            Text(hint, style = LauncherType.Label, color = LauncherColors.ChalkDim, maxLines = 1, textAlign = TextAlign.Center)
        }
    }
}

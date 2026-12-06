package com.pixiv.pauxv

import android.app.Activity
import android.content.Context
import android.content.res.Resources
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner

/**
 * One row of Pixiv's local browsing-history queue. Pixiv stores only IDs and
 * timestamps here; metadata is loaded on demand from the app API.
 */
internal data class LocalHistoryEntry(
    val workId: Long,
    val userId: Long,
    val viewName: String?,
    val viewData: String?,
    val contentType: String,
    val createdAt: Long
) {
    val key: String get() = "$contentType-$workId"
}

internal fun createHistoryModeBar(
    activity: Activity,
    owner: SettingsComposeOwner,
    hostContext: Context,
    moduleResources: Resources,
    initialLocal: Boolean,
    onSelect: (Boolean) -> Unit
): ComposeView {
    val moduleContext = SettingsComposeContext(hostContext, moduleResources)
    return ComposeView(moduleContext).apply {
        setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnDetachedFromWindow)
        setViewTreeLifecycleOwner(owner)
        setViewTreeSavedStateRegistryOwner(owner)
        setViewTreeViewModelStoreOwner(owner)
        setContent {
            CompositionLocalProvider(
                LocalContext provides moduleContext,
                LocalResources provides moduleResources
            ) {
                PauxvTheme {
                    HistoryModeBar(initialLocal = initialLocal, onSelect = onSelect)
                }
            }
        }
    }
}

/**
 * Compose 1.13 resolves the window recomposer from the top of the view tree,
 * so expose the module-owned lifecycle/saved-state owners there as well.
 */
internal fun tagHistoryComposeOwner(activity: Activity, owner: SettingsComposeOwner) {
    activity.window?.decorView?.let { root ->
        root.setViewTreeLifecycleOwner(owner)
        root.setViewTreeSavedStateRegistryOwner(owner)
        root.setViewTreeViewModelStoreOwner(owner)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun HistoryModeBar(initialLocal: Boolean, onSelect: (Boolean) -> Unit) {
    var local by remember { mutableStateOf(initialLocal) }
    Surface(color = MaterialTheme.colorScheme.surface) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
        ) {
            ToggleButton(
                checked = !local,
                onCheckedChange = {
                    if (it && local) {
                        local = false
                        onSelect(false)
                    }
                },
                shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                modifier = Modifier
                    .weight(1f)
                    .semantics { role = Role.RadioButton }
            ) {
                Text(
                    text = stringResource(R.string.history_tab_pixiv),
                    style = if (local) {
                        MaterialTheme.typography.labelLarge
                    } else {
                        MaterialTheme.typography.labelLargeEmphasized
                    }
                )
            }
            ToggleButton(
                checked = local,
                onCheckedChange = {
                    if (it && !local) {
                        local = true
                        onSelect(true)
                    }
                },
                shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                modifier = Modifier
                    .weight(1f)
                    .semantics { role = Role.RadioButton }
            ) {
                Text(
                    text = stringResource(R.string.history_tab_local),
                    style = if (local) {
                        MaterialTheme.typography.labelLargeEmphasized
                    } else {
                        MaterialTheme.typography.labelLarge
                    }
                )
            }
        }
    }
}

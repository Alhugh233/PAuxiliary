package com.pixiv.pauxv

import android.app.Activity
import android.app.Application
import android.app.Dialog
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.ViewGroup
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.rememberSliderState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlin.math.roundToInt

private const val MODULE_PACKAGE = "com.pixiv.pauxv"

internal class SettingsComposeContext(
    base: Context,
    private val moduleRes: Resources
) : ContextWrapper(base) {
    override fun getResources(): Resources = moduleRes
    override fun getAssets() = moduleRes.assets
}

internal class SettingsComposeOwner(private val activity: Activity) :
    LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val registry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private var disposed = false

    override val lifecycle: Lifecycle
        get() = registry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    override val viewModelStore = ViewModelStore()

    private val callbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            if (activity === this@SettingsComposeOwner.activity) {
                registry.currentState = Lifecycle.State.CREATED
            }
        }

        override fun onActivityStarted(activity: Activity) {
            if (activity === this@SettingsComposeOwner.activity) {
                registry.currentState = Lifecycle.State.STARTED
            }
        }

        override fun onActivityResumed(activity: Activity) {
            if (activity === this@SettingsComposeOwner.activity) {
                registry.currentState = Lifecycle.State.RESUMED
            }
        }

        override fun onActivityPaused(activity: Activity) {
            if (activity === this@SettingsComposeOwner.activity) {
                registry.currentState = Lifecycle.State.STARTED
            }
        }

        override fun onActivityStopped(activity: Activity) {
            if (activity === this@SettingsComposeOwner.activity) {
                registry.currentState = Lifecycle.State.CREATED
            }
        }

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) {
            if (activity === this@SettingsComposeOwner.activity) {
                dispose()
            }
        }
    }

    init {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
        activity.application.registerActivityLifecycleCallbacks(callbacks)
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        runCatching { registry.currentState = Lifecycle.State.DESTROYED }
        runCatching {
            activity.application.unregisterActivityLifecycleCallbacks(callbacks)
        }
    }
}

internal fun showModuleSettings(
    activity: Activity,
    hostContext: Context,
    moduleResources: Resources
) {
    val moduleContext = SettingsComposeContext(hostContext, moduleResources)
    val owner = SettingsComposeOwner(activity)
    val dialog = Dialog(activity, android.R.style.Theme_DeviceDefault_NoActionBar)

    val composeView = ComposeView(moduleContext).apply {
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
                    ModuleSettingsScreen(
                        context = moduleContext,
                        version = moduleVersion(hostContext),
                        onClose = { dialog.dismiss() }
                    )
                }
            }
        }
    }

    dialog.setContentView(composeView)
    dialog.setCanceledOnTouchOutside(false)
    dialog.window?.let { window ->
        window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
        window.setDimAmount(0f)
        window.decorView?.let { root ->
            root.setViewTreeLifecycleOwner(owner)
            root.setViewTreeSavedStateRegistryOwner(owner)
            root.setViewTreeViewModelStoreOwner(owner)
        }
    }
    dialog.setOnDismissListener { owner.dispose() }
    dialog.show()
    dialog.window?.setLayout(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.MATCH_PARENT
    )
}

internal fun showTrendTagDialog(
    activity: Activity,
    hostContext: Context,
    moduleResources: Resources,
    tag: String,
    hasWork: Boolean,
    onSearch: () -> Unit,
    onOpenWork: () -> Unit,
    onWorkInfo: () -> Unit
) {
    val moduleContext = SettingsComposeContext(hostContext, moduleResources)
    val owner = SettingsComposeOwner(activity)
    val dialog = Dialog(activity, android.R.style.Theme_DeviceDefault_Dialog_NoActionBar)
    val composeView = ComposeView(moduleContext).apply {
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
                    TrendTagDialogContent(
                        tag = tag,
                        hasWork = hasWork,
                        onDismiss = { dialog.dismiss() },
                        onSearch = onSearch,
                        onOpenWork = onOpenWork,
                        onWorkInfo = onWorkInfo
                    )
                }
            }
        }
    }
    dialog.setContentView(composeView)
    dialog.setCanceledOnTouchOutside(true)
    dialog.window?.let { window ->
        window.setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
        window.setDimAmount(0.45f)
        window.decorView?.let { root ->
            root.setViewTreeLifecycleOwner(owner)
            root.setViewTreeSavedStateRegistryOwner(owner)
            root.setViewTreeViewModelStoreOwner(owner)
        }
    }
    dialog.setOnDismissListener { owner.dispose() }
    dialog.show()
    dialog.window?.setLayout(
        ViewGroup.LayoutParams.WRAP_CONTENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )
}

@Composable
private fun TrendTagDialogContent(
    tag: String,
    hasWork: Boolean,
    onDismiss: () -> Unit,
    onSearch: () -> Unit,
    onOpenWork: () -> Unit,
    onWorkInfo: () -> Unit
) {
    Surface(
        modifier = Modifier
            .widthIn(min = 280.dp, max = 560.dp)
            .fillMaxWidth(0.9f),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerHigh
    ) {
        Column(Modifier.padding(20.dp)) {
            Text(
                text = stringResource(R.string.trend_tag_dialog_title, tag),
                style = MaterialTheme.typography.titleLargeEmphasized
            )
            Spacer(Modifier.height(16.dp))
            Button(
                onClick = {
                    onDismiss()
                    onSearch()
                },
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.trend_tag_search))
            }
            Spacer(Modifier.height(8.dp))
            FilledTonalButton(
                onClick = {
                    onDismiss()
                    onOpenWork()
                },
                enabled = hasWork,
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.trend_tag_open_work))
            }
            Spacer(Modifier.height(8.dp))
            FilledTonalButton(
                onClick = {
                    onDismiss()
                    onWorkInfo()
                },
                enabled = hasWork,
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.trend_tag_work_info))
            }
            Spacer(Modifier.height(4.dp))
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.End)
            ) {
                Text(stringResource(R.string.cancel))
            }
        }
    }
}

private fun moduleVersion(context: Context): String {
    return runCatching {
        context.packageManager.getPackageInfo(MODULE_PACKAGE, 0).versionName
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "1.5.1"
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun ModuleSettingsScreen(
    context: Context,
    version: String,
    onClose: () -> Unit
) {
    var tab by remember { mutableIntStateOf(0) }

    Surface(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(modifier = Modifier.fillMaxSize()) {
            SettingsHeader(version = version, onClose = onClose)
            SettingsTabBar(tab = tab, onSelect = { tab = it })
            Spacer(Modifier.height(4.dp))
            Box(modifier = Modifier.weight(1f)) {
                Crossfade(
                    targetState = tab,
                    animationSpec = MaterialTheme.motionScheme.defaultEffectsSpec<Float>(),
                    label = "settings-tab"
                ) { current ->
                    if (current == 0) {
                        ConfigScreen(context, Modifier.fillMaxSize())
                    } else {
                        AboutScreen(version, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsHeader(version: String, onClose: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.module_settings),
                style = MaterialTheme.typography.headlineSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.settings_version, version),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        FilledTonalButton(
            onClick = onClose,
            shape = MaterialTheme.shapes.extraLarge,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
        ) {
            Text(
                text = stringResource(R.string.settings_close),
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsTabBar(tab: Int, onSelect: (Int) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween)
    ) {
        ToggleButton(
            checked = tab == 0,
            onCheckedChange = { if (it && tab != 0) onSelect(0) },
            shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
            modifier = Modifier
                .weight(1f)
                .semantics { role = Role.RadioButton }
        ) {
            Text(
                text = stringResource(R.string.settings_tab_config),
                style = if (tab == 0) {
                    MaterialTheme.typography.labelLargeEmphasized
                } else {
                    MaterialTheme.typography.labelLarge
                }
            )
        }
        ToggleButton(
            checked = tab == 1,
            onCheckedChange = { if (it && tab != 1) onSelect(1) },
            shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
            modifier = Modifier
                .weight(1f)
                .semantics { role = Role.RadioButton }
        ) {
            Text(
                text = stringResource(R.string.settings_tab_about),
                style = if (tab == 1) {
                    MaterialTheme.typography.labelLargeEmphasized
                } else {
                    MaterialTheme.typography.labelLarge
                }
            )
        }
    }
}

@Composable
private fun ConfigScreen(context: Context, modifier: Modifier = Modifier) {
    var badges by remember { mutableStateOf(ModulePrefs.specialBadges(context)) }
    var blurCovers by remember { mutableStateOf(ModulePrefs.blurCovers(context)) }
    var blurDetail by remember { mutableStateOf(ModulePrefs.blurDetail(context)) }
    var m3eDialogs by remember { mutableStateOf(ModulePrefs.m3eDialogs(context)) }
    var unlockHistory by remember { mutableStateOf(ModulePrefs.unlockHistory(context)) }
    var adBlock by remember { mutableStateOf(ModulePrefs.adBlock(context)) }
    var radius by remember { mutableIntStateOf(ModulePrefs.blurRadius(context)) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        item {
            SettingsSection(title = stringResource(R.string.settings_section_toggleable)) {
                FeatureSwitchRow(
                    index = 0,
                    count = 6,
                    title = stringResource(R.string.settings_ad_block_title),
                    description = stringResource(R.string.settings_ad_block_desc),
                    checked = adBlock,
                    onCheckedChange = {
                        adBlock = it
                        ModulePrefs.setAdBlock(context, it)
                    }
                )
                FeatureSwitchRow(
                    index = 1,
                    count = 6,
                    title = stringResource(R.string.settings_m3e_title),
                    description = stringResource(R.string.settings_m3e_desc),
                    checked = m3eDialogs,
                    onCheckedChange = {
                        m3eDialogs = it
                        ModulePrefs.setM3eDialogs(context, it)
                    }
                )
                FeatureSwitchRow(
                    index = 2,
                    count = 6,
                    title = stringResource(R.string.settings_unlock_history_title),
                    description = stringResource(R.string.settings_unlock_history_desc),
                    checked = unlockHistory,
                    onCheckedChange = {
                        unlockHistory = it
                        ModulePrefs.setUnlockHistory(context, it)
                    }
                )
                FeatureSwitchRow(
                    index = 3,
                    count = 6,
                    title = stringResource(R.string.settings_badges_title),
                    description = stringResource(R.string.settings_badges_desc),
                    checked = badges,
                    onCheckedChange = {
                        badges = it
                        ModulePrefs.setSpecialBadges(context, it)
                    }
                )
                FeatureSwitchRow(
                    index = 4,
                    count = 6,
                    title = stringResource(R.string.settings_blur_covers_title),
                    description = stringResource(R.string.settings_blur_covers_desc),
                    checked = blurCovers,
                    onCheckedChange = {
                        blurCovers = it
                        ModulePrefs.setBlurCovers(context, it)
                    }
                )
                FeatureSwitchRow(
                    index = 5,
                    count = 6,
                    title = stringResource(R.string.settings_blur_detail_title),
                    description = stringResource(R.string.settings_blur_detail_desc),
                    checked = blurDetail,
                    onCheckedChange = {
                        blurDetail = it
                        ModulePrefs.setBlurDetail(context, it)
                    }
                )
                BlurRadiusRow(
                    radius = radius,
                    onRadiusChange = {
                        val value = it.coerceIn(
                            ModulePrefs.MIN_BLUR_RADIUS,
                            ModulePrefs.MAX_BLUR_RADIUS
                        )
                        radius = value
                        ModulePrefs.setBlurRadius(context, value)
                    }
                )
            }
        }

        item {
            CloudSyncSection(context)
        }

        item {
            SettingsSection(title = stringResource(R.string.settings_section_always_on)) {
                AlwaysOnRow(
                    index = 0,
                    count = 4,
                    title = stringResource(R.string.settings_pid_title),
                    description = stringResource(R.string.settings_pid_desc)
                )
                AlwaysOnRow(
                    index = 1,
                    count = 4,
                    title = stringResource(R.string.settings_sidebar_title),
                    description = stringResource(R.string.settings_sidebar_desc)
                )
                AlwaysOnRow(
                    index = 2,
                    count = 4,
                    title = stringResource(R.string.settings_work_detail_title),
                    description = stringResource(R.string.settings_work_detail_desc)
                )
                AlwaysOnRow(
                    index = 3,
                    count = 4,
                    title = stringResource(R.string.settings_trial_title),
                    description = stringResource(R.string.settings_trial_desc)
                )
            }
        }
    }
}

@Composable
private fun CloudSyncSection(context: Context) {
    val app = context.applicationContext
    val moduleApk = moduleApkPath(app)
    var ownerRepo by remember { mutableStateOf(ModulePrefs.cloudOwnerRepo(app)) }
    var branch by remember { mutableStateOf(ModulePrefs.cloudBranch(app)) }
    var path by remember { mutableStateOf(ModulePrefs.cloudPath(app)) }
    var token by remember { mutableStateOf("") }
    var hasToken by remember { mutableStateOf(CloudTokenStore.hasToken(app)) }
    var autoSync by remember { mutableStateOf(ModulePrefs.cloudAutoEnabled(app)) }
    var periodic by remember { mutableStateOf(ModulePrefs.cloudPeriodicEnabled(app)) }
    var state by remember { mutableStateOf(HistoryCloudSync.currentState()) }
    var localMessage by remember { mutableStateOf<String?>(null) }

    DisposableEffect(Unit) {
        val listener: (CloudSyncState) -> Unit = { state = it }
        HistoryCloudSync.addListener(listener)
        onDispose { HistoryCloudSync.removeListener(listener) }
    }

    val saveConfig: () -> Boolean = {
        val repo = ownerRepo.trim()
        val repoParts = repo.split('/')
        if (repoParts.size != 2 || repoParts.any { it.isBlank() }) {
            localMessage = context.getString(R.string.settings_cloud_invalid_repo)
            false
        } else if (token.isBlank() && !hasToken) {
            localMessage = context.getString(R.string.settings_cloud_token_required)
            false
        } else if (token.isNotBlank() && !CloudTokenStore.save(app, token)) {
            localMessage = context.getString(R.string.settings_cloud_token_save_failed)
            false
        } else {
            if (token.isNotBlank()) {
                token = ""
                hasToken = true
            }
            ModulePrefs.setCloudOwnerRepo(app, repo)
            ModulePrefs.setCloudBranch(app, branch)
            ModulePrefs.setCloudPath(app, path)
            ModulePrefs.setCloudAutoEnabled(app, autoSync)
            ModulePrefs.setCloudPeriodicEnabled(app, periodic)
            CloudSyncScheduler.refresh(app, moduleApk)
            localMessage = context.getString(R.string.settings_cloud_saved)
            true
        }
    }

    SettingsSection(title = stringResource(R.string.settings_cloud_section)) {
        FeatureSwitchRow(
            index = 0,
            count = 2,
            title = stringResource(R.string.settings_cloud_auto_title),
            description = stringResource(R.string.settings_cloud_auto_desc),
            checked = autoSync,
            onCheckedChange = {
                autoSync = it
                ModulePrefs.setCloudAutoEnabled(app, it)
                CloudSyncScheduler.refresh(app, moduleApk)
            }
        )
        FeatureSwitchRow(
            index = 1,
            count = 2,
            title = stringResource(R.string.settings_cloud_periodic_title),
            description = stringResource(R.string.settings_cloud_periodic_desc),
            checked = periodic,
            onCheckedChange = {
                periodic = it
                ModulePrefs.setCloudPeriodicEnabled(app, it)
                CloudSyncScheduler.refresh(app, moduleApk)
            }
        )
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.largeIncreased,
            color = MaterialTheme.colorScheme.surfaceContainerLow
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.settings_cloud_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = ownerRepo,
                    onValueChange = { ownerRepo = it },
                    singleLine = true,
                    label = { Text(stringResource(R.string.settings_cloud_repo)) },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = branch,
                        onValueChange = { branch = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.settings_cloud_branch)) },
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = path,
                        onValueChange = { path = it },
                        singleLine = true,
                        label = { Text(stringResource(R.string.settings_cloud_path)) },
                        modifier = Modifier.weight(1.6f)
                    )
                }
                OutlinedTextField(
                    value = token,
                    onValueChange = { token = it },
                    singleLine = true,
                    label = {
                        Text(
                            stringResource(
                                if (hasToken) R.string.settings_cloud_token_saved
                                else R.string.settings_cloud_token
                            )
                        )
                    },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Button(
                        onClick = { saveConfig() },
                        shape = MaterialTheme.shapes.extraLarge
                    ) {
                        Text(stringResource(R.string.settings_cloud_save))
                    }
                    FilledTonalButton(
                        onClick = {
                            if (saveConfig()) {
                                localMessage = null
                                HistoryCloudSync.sync(app, moduleApk, "manual")
                            }
                        },
                        enabled = !state.running,
                        shape = MaterialTheme.shapes.extraLarge
                    ) {
                        if (state.running) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(stringResource(R.string.settings_cloud_sync_now))
                        }
                    }
                    if (hasToken) {
                        TextButton(
                            onClick = {
                                CloudTokenStore.clear(app)
                                hasToken = false
                                token = ""
                                autoSync = false
                                periodic = false
                                ModulePrefs.setCloudAutoEnabled(app, false)
                                ModulePrefs.setCloudPeriodicEnabled(app, false)
                                CloudSyncScheduler.refresh(app, moduleApk)
                                localMessage =
                                    context.getString(R.string.settings_cloud_token_cleared)
                            }
                        ) {
                            Text(stringResource(R.string.settings_cloud_clear_token))
                        }
                    }
                }
                val status = cloudStatusText(context, state, localMessage)
                if (status.isNotEmpty()) {
                    Text(
                        text = status,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = cloudLastSyncText(context),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun moduleApkPath(context: Context): String {
    return runCatching {
        context.packageManager.getApplicationInfo(MODULE_PACKAGE, 0).sourceDir
    }.getOrNull().orEmpty()
}

private fun cloudStatusText(
    context: Context,
    state: CloudSyncState,
    localMessage: String?
): String {
    if (localMessage != null) return localMessage
    if (state.running) return context.getString(R.string.settings_cloud_running)
    return when (state.code) {
        null -> ""
        CloudSyncCode.SUCCESS -> {
            if (state.uploaded == 0 && state.downloaded == 0) {
                context.getString(R.string.settings_cloud_up_to_date)
            } else {
                context.getString(
                    R.string.settings_cloud_success,
                    state.uploaded,
                    state.downloaded
                )
            }
        }
        CloudSyncCode.NOT_CONFIGURED ->
            context.getString(R.string.settings_cloud_not_configured)
        CloudSyncCode.NO_TOKEN ->
            context.getString(R.string.settings_cloud_token_required)
        CloudSyncCode.AUTH_FAILED ->
            context.getString(R.string.settings_cloud_auth_failed)
        CloudSyncCode.RATE_LIMITED -> {
            val until = state.rateLimitUntil
            val text = if (until > 0) {
                SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(until))
            } else {
                "—"
            }
            context.getString(R.string.settings_cloud_rate_limit, text)
        }
        CloudSyncCode.NETWORK_ERROR ->
            context.getString(R.string.settings_cloud_network, state.detail.orEmpty())
        CloudSyncCode.REMOTE_INVALID ->
            context.getString(R.string.settings_cloud_remote_invalid)
        CloudSyncCode.CONFLICT ->
            context.getString(R.string.settings_cloud_conflict)
        CloudSyncCode.BUSY ->
            context.getString(R.string.settings_cloud_busy)
        CloudSyncCode.UNKNOWN ->
            context.getString(R.string.settings_cloud_unknown, state.detail.orEmpty())
    }
}

private fun cloudLastSyncText(context: Context): String {
    val at = ModulePrefs.cloudLastSyncAt(context)
    if (at <= 0L) return context.getString(R.string.settings_cloud_never)
    val formatted = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        .format(Date(at))
    return context.getString(R.string.settings_cloud_last_sync, formatted)
}

@Composable
private fun AboutScreen(version: String, modifier: Modifier = Modifier) {
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Column(modifier = Modifier.padding(24.dp)) {
                    Text(
                        text = "PAuxiliary",
                        style = MaterialTheme.typography.headlineMediumEmphasized,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                    Spacer(Modifier.height(10.dp))
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f)
                    ) {
                        Text(
                            text = stringResource(R.string.settings_version, version),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                        )
                    }
                    Spacer(Modifier.height(18.dp))
                    Text(
                        text = stringResource(R.string.settings_about_desc),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onPrimaryContainer
                    )
                }
            }
        }
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.largeIncreased,
                color = MaterialTheme.colorScheme.surfaceContainerLow
            ) {
                Text(
                    text = stringResource(R.string.settings_about_tech),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .width(4.dp)
                    .height(18.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmallEmphasized,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
        Spacer(Modifier.height(10.dp))
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            content = content
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun FeatureSwitchRow(
    index: Int,
    count: Int,
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    SegmentedListItem(
        checked = checked,
        onCheckedChange = onCheckedChange,
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        content = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium
            )
        },
        supportingContent = {
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp)
            )
        },
        trailingContent = {
            Switch(checked = checked, onCheckedChange = null)
        },
        colors = ListItemDefaults.segmentedColors()
    )
}

@Composable
private fun BlurRadiusRow(radius: Int, onRadiusChange: (Int) -> Unit) {
    val sliderState = rememberSliderState(
        value = radius.toFloat(),
        steps = ModulePrefs.MAX_BLUR_RADIUS - ModulePrefs.MIN_BLUR_RADIUS - 1,
        trackRange = ModulePrefs.MIN_BLUR_RADIUS.toFloat()..ModulePrefs.MAX_BLUR_RADIUS.toFloat()
    )
    val label = stringResource(R.string.settings_blur_radius)
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.largeIncreased,
        color = MaterialTheme.colorScheme.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "${sliderState.value.roundToInt()}dp",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Slider(
                state = sliderState,
                onValueChange = {
                    sliderState.value = it
                    onRadiusChange(it.roundToInt())
                },
                modifier = Modifier.semantics { contentDescription = label }
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AlwaysOnRow(
    index: Int,
    count: Int,
    title: String,
    description: String
) {
    SegmentedListItem(
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        content = {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium
            )
        },
        supportingContent = {
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp)
            )
        },
        trailingContent = {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Text(
                    text = stringResource(R.string.settings_on),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        },
        colors = ListItemDefaults.segmentedColors()
    )
}

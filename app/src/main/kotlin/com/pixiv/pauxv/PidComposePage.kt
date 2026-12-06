package com.pixiv.pauxv

import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Resources
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Shapes
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import java.util.Locale

private val PidLightColors = lightColorScheme(
    primary = Color(0xFF00639B),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFC9E6FF),
    onPrimaryContainer = Color(0xFF001D33),
    secondaryContainer = Color(0xFFDDE1F9),
    onSecondaryContainer = Color(0xFF161B2C),
    surface = Color(0xFFFBF8FF),
    onSurface = Color(0xFF1B1B21),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF4F2FA),
    surfaceContainer = Color(0xFFEEECF4),
    surfaceContainerHigh = Color(0xFFE8E6EE),
    surfaceContainerHighest = Color(0xFFE2E0E9),
    surfaceVariant = Color(0xFFE1E2EC),
    onSurfaceVariant = Color(0xFF45464F),
    outline = Color(0xFF757780)
)

private val PidDarkColors = darkColorScheme(
    primary = Color(0xFF96CCFF),
    onPrimary = Color(0xFF003354),
    primaryContainer = Color(0xFF004A75),
    onPrimaryContainer = Color(0xFFC9E6FF),
    secondaryContainer = Color(0xFF3F4759),
    onSecondaryContainer = Color(0xFFDDE1F9),
    surface = Color(0xFF121318),
    onSurface = Color(0xFFE4E1E9),
    surfaceContainerLowest = Color(0xFF0C0D12),
    surfaceContainerLow = Color(0xFF191A20),
    surfaceContainer = Color(0xFF1D1E24),
    surfaceContainerHigh = Color(0xFF27282F),
    surfaceContainerHighest = Color(0xFF32333A),
    surfaceVariant = Color(0xFF45464F),
    onSurfaceVariant = Color(0xFFC5C6D0),
    outline = Color(0xFF8F909A)
)

private val PidTypography = Typography(
    headlineMedium = TextStyle(
        fontSize = 28.sp,
        lineHeight = 34.sp,
        fontWeight = FontWeight.Bold
    ),
    headlineSmall = TextStyle(
        fontSize = 24.sp,
        lineHeight = 30.sp,
        fontWeight = FontWeight.Bold
    ),
    titleLarge = TextStyle(
        fontSize = 22.sp,
        lineHeight = 28.sp,
        fontWeight = FontWeight.Bold
    ),
    titleMedium = TextStyle(
        fontSize = 17.sp,
        lineHeight = 24.sp,
        fontWeight = FontWeight.SemiBold
    ),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 16.sp),
    labelLarge = TextStyle(
        fontSize = 14.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.Medium
    ),
    labelMedium = TextStyle(
        fontSize = 12.sp,
        lineHeight = 16.sp,
        fontWeight = FontWeight.Medium
    ),
    labelSmall = TextStyle(
        fontSize = 11.sp,
        lineHeight = 15.sp,
        fontWeight = FontWeight.Medium
    )
)

private val PidShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

internal data class PidUiStrings(
    val title: String,
    val description: String,
    val hint: String,
    val search: String,
    val searching: String,
    val empty: String,
    val failed: String,
    val fallbackHint: String,
    val typeIllust: String,
    val typeNovel: String,
    val typeUser: String,
    val typeIllustSeries: String,
    val typeNovelSeries: String,
    val userStats: String,
    val premium: String,
    val itemCount: String,
    val directOpen: String,
    val selectType: String,
    val cancel: String
)

private class ModuleComposeContext(
    base: Context,
    private val moduleRes: Resources
) : ContextWrapper(base) {
    override fun getResources(): Resources = moduleRes
    override fun getAssets() = moduleRes.assets
}

private class HostComposeOwner(private val activity: Activity) :
    LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {
    private val registry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)

    override val lifecycle: Lifecycle
        get() = registry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateController.savedStateRegistry

    override val viewModelStore = ViewModelStore()

    private val callbacks = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            if (activity === this@HostComposeOwner.activity) {
                registry.currentState = Lifecycle.State.CREATED
            }
        }

        override fun onActivityStarted(activity: Activity) {
            if (activity === this@HostComposeOwner.activity) {
                registry.currentState = Lifecycle.State.STARTED
            }
        }

        override fun onActivityResumed(activity: Activity) {
            if (activity === this@HostComposeOwner.activity) {
                registry.currentState = Lifecycle.State.RESUMED
            }
        }

        override fun onActivityPaused(activity: Activity) {
            if (activity === this@HostComposeOwner.activity) {
                registry.currentState = Lifecycle.State.STARTED
            }
        }

        override fun onActivityStopped(activity: Activity) {
            if (activity === this@HostComposeOwner.activity) {
                registry.currentState = Lifecycle.State.CREATED
            }
        }

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

        override fun onActivityDestroyed(activity: Activity) {
            if (activity === this@HostComposeOwner.activity) {
                registry.currentState = Lifecycle.State.DESTROYED
                activity.application.unregisterActivityLifecycleCallbacks(this)
            }
        }
    }

    init {
        savedStateController.performAttach()
        savedStateController.performRestore(null)
        registry.currentState = Lifecycle.State.RESUMED
        activity.application.registerActivityLifecycleCallbacks(callbacks)
    }
}

internal fun createPidComposeView(
    activity: Activity,
    hostContext: Context,
    moduleResources: Resources,
    strings: PidUiStrings,
    onOpen: (PidTarget, Long, Long?) -> Unit,
    onInvalid: () -> Unit
): ComposeView {
    val moduleContext = ModuleComposeContext(hostContext, moduleResources)
    val owner = HostComposeOwner(activity)

    // Compose 1.13 resolves its window recomposer from the top of the host view
    // tree. Tag the host decor view with the module-owned lifecycle/savedstate
    // owners so the module classloader can find them.
    activity.window?.decorView?.let { root ->
        root.setViewTreeLifecycleOwner(owner)
        root.setViewTreeSavedStateRegistryOwner(owner)
        root.setViewTreeViewModelStoreOwner(owner)
    }

    android.util.Log.i(
        "PAuxiliary",
        "PID: ComposeView classloader=${ComposeView::class.java.classLoader}"
    )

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
                PidComposeTheme {
                    PidScreen(
                        strings = strings,
                        searchContext = moduleContext,
                        onOpen = onOpen,
                        onInvalid = onInvalid
                    )
                }
            }
        }
    }
}

@Composable
private fun PidComposeTheme(content: @Composable () -> Unit) {
    MaterialExpressiveTheme(
        colorScheme = if (isSystemInDarkTheme()) PidDarkColors else PidLightColors,
        motionScheme = MotionScheme.expressive(),
        typography = PidTypography,
        shapes = PidShapes,
        content = content
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PidScreen(
    strings: PidUiStrings,
    searchContext: Context,
    onOpen: (PidTarget, Long, Long?) -> Unit,
    onInvalid: () -> Unit
) {
    var pid by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var searched by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<PidSearchResult>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    var directOpen by remember { mutableStateOf(false) }
    var directPid by remember { mutableStateOf<Long?>(null) }
    val handler = remember { Handler(Looper.getMainLooper()) }

    fun search() {
        val value = pid.trim().toLongOrNull()
        if (value == null || value <= 0L) {
            onInvalid()
            return
        }
        if (loading) return
        loading = true
        searched = false
        error = null
        results = emptyList()
        Thread {
            val outcome = runCatching { PidSearchClient.search(searchContext, value) }
            handler.post {
                loading = false
                searched = true
                outcome.onSuccess { results = it }
                    .onFailure {
                        android.util.Log.e("PAuxiliary", "PID search failed", it)
                        error = it.message ?: it.javaClass.simpleName
                    }
            }
        }.start()
    }

    fun openDirect() {
        val value = pid.trim().toLongOrNull()
        if (value == null || value <= 0L) {
            onInvalid()
        } else {
            directPid = value
            directOpen = true
        }
    }

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 32.dp)
        ) {
            PidHero(strings = strings)
            Spacer(Modifier.height(24.dp))
            PidSearchPanel(
                pid = pid,
                onPidChange = { pid = it },
                loading = loading,
                strings = strings,
                onSearch = { search() },
                onDirectOpen = { openDirect() }
            )
            Spacer(Modifier.height(20.dp))

            val currentError = error
            val pidValue = pid.trim().toLongOrNull()
            when {
                currentError != null -> {
                    PidStatusPanel(
                        badge = "!",
                        title = String.format(Locale.getDefault(), strings.failed, currentError),
                        body = strings.fallbackHint,
                        isError = true
                    )
                    Spacer(Modifier.height(16.dp))
                    if (pidValue != null && pidValue > 0L) {
                        PidFallbackButtons(pidValue, strings, onOpen)
                    }
                }

                searched && !loading && results.isEmpty() -> {
                    PidStatusPanel(
                        badge = "0",
                        title = strings.empty,
                        body = strings.fallbackHint,
                        isError = false
                    )
                    Spacer(Modifier.height(16.dp))
                    if (pidValue != null && pidValue > 0L) {
                        PidFallbackButtons(pidValue, strings, onOpen)
                    }
                }

                results.isNotEmpty() -> {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
                    ) {
                        results.forEachIndexed { index, result ->
                            PidResultItem(
                                index = index,
                                count = results.size,
                                result = result,
                                strings = strings,
                                onOpen = onOpen
                            )
                        }
                    }
                }
            }
        }
        if (directOpen) {
            val targetPid = directPid
            if (targetPid != null) {
                DirectOpenDialog(
                    strings = strings,
                    pid = targetPid,
                    onDismiss = { directOpen = false },
                    onSelect = { target ->
                        directOpen = false
                        onOpen(target, targetPid, null)
                    }
                )
            }
        }
    }
}

@Composable
private fun PidHero(strings: PidUiStrings) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Surface(
            modifier = Modifier.size(64.dp),
            shape = RoundedCornerShape(22.dp),
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "PID",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = strings.title,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = strings.description,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PidSearchPanel(
    pid: String,
    onPidChange: (String) -> Unit,
    loading: Boolean,
    strings: PidUiStrings,
    onSearch: () -> Unit,
    onDirectOpen: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            OutlinedTextField(
                value = pid,
                onValueChange = { input -> onPidChange(input.filter { it.isDigit() }) },
                label = { Text(strings.hint) },
                singleLine = true,
                shape = MaterialTheme.shapes.extraLarge,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Search
                ),
                keyboardActions = KeyboardActions(onSearch = { onSearch() }),
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(12.dp))
            Button(
                onClick = onSearch,
                enabled = !loading,
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp)
            ) {
                if (loading) {
                    LoadingIndicator(
                        modifier = Modifier.size(20.dp),
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(strings.searching, style = MaterialTheme.typography.labelLarge)
                } else {
                    Text(strings.search, style = MaterialTheme.typography.labelLarge)
                }
            }
            Spacer(Modifier.height(10.dp))
            FilledTonalButton(
                onClick = onDirectOpen,
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(strings.directOpen, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

@Composable
private fun PidStatusPanel(
    badge: String,
    title: String,
    body: String?,
    isError: Boolean
) {
    val container = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val badgeContainer = if (isError) {
        MaterialTheme.colorScheme.error
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val badgeContent = if (isError) {
        MaterialTheme.colorScheme.onError
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    val titleColor = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    val bodyColor = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer.copy(alpha = 0.8f)
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = container
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(56.dp),
                shape = RoundedCornerShape(18.dp),
                color = badgeContainer
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = badgeContent
                    )
                }
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = titleColor
                )
                if (body != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = body,
                        style = MaterialTheme.typography.bodySmall,
                        color = bodyColor
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DirectOpenDialog(
    strings: PidUiStrings,
    pid: Long,
    onDismiss: () -> Unit,
    onSelect: (PidTarget) -> Unit
) {
    val targets = pidTargets(strings)
    AlertDialog(
        onDismissRequest = onDismiss,
        shape = MaterialTheme.shapes.extraLarge,
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        title = {
            Text(
                text = "${strings.directOpen} · PID $pid",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)
            ) {
                Text(
                    text = strings.selectType,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                targets.forEachIndexed { index, (target, label) ->
                    SegmentedListItem(
                        onClick = { onSelect(target) },
                        shapes = ListItemDefaults.segmentedShapes(
                            index = index,
                            count = targets.size
                        ),
                        content = {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.titleMedium
                            )
                        },
                        colors = ListItemDefaults.segmentedColors()
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(strings.cancel)
            }
        }
    )
}

private fun pidTargets(strings: PidUiStrings): List<Pair<PidTarget, String>> =
    listOf(
        PidTarget.ILLUST to strings.typeIllust,
        PidTarget.NOVEL to strings.typeNovel,
        PidTarget.USER to strings.typeUser,
        PidTarget.ILLUST_SERIES to strings.typeIllustSeries,
        PidTarget.NOVEL_SERIES to strings.typeNovelSeries
    )

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PidResultItem(
    index: Int,
    count: Int,
    result: PidSearchResult,
    strings: PidUiStrings,
    onOpen: (PidTarget, Long, Long?) -> Unit
) {
    val info = result.userInfo
    val isUser = result.target == PidTarget.USER

    SegmentedListItem(
        onClick = { onOpen(result.target, result.id, result.userId) },
        shapes = ListItemDefaults.segmentedShapes(index = index, count = count),
        leadingContent = {
            PidThumbnail(
                url = if (isUser) info?.avatarUrl else result.thumbnailUrl,
                size = if (isUser) 64.dp else 76.dp,
                shape = if (isUser) CircleShape else RoundedCornerShape(18.dp),
                fallback = (if (isUser) info?.name else result.title)
                    ?.trim()
                    ?.take(1)
                    ?.ifBlank { "?" }
                    ?: "?"
            )
        },
        overlineContent = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = targetLabel(result.target, strings),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                if (isUser && info?.isPremium == true) {
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = strings.premium,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = "PID ${result.id}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        },
        content = {
            Text(
                text = result.title.ifBlank { "PID ${result.id}" },
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        },
        supportingContent = {
            Column(modifier = Modifier.fillMaxWidth()) {
                if (result.subtitle.isNotBlank()) {
                    Text(
                        text = result.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (isUser && info != null) {
                    if (info.comment.isNotBlank()) {
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = info.comment,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = String.format(
                            Locale.getDefault(),
                            strings.userStats,
                            info.totalIllusts,
                            info.totalManga,
                            info.totalNovels,
                            info.totalFollowUsers
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val itemCount = result.itemCount
                if (!isUser && itemCount != null) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = String.format(
                            Locale.getDefault(),
                            strings.itemCount,
                            itemCount
                        ),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        },
        colors = ListItemDefaults.segmentedColors()
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PidThumbnail(
    url: String?,
    size: Dp,
    shape: Shape,
    fallback: String
) {
    val density = LocalDensity.current
    val targetPx = with(density) { size.roundToPx() }
    var bitmap by remember(url, targetPx) {
        mutableStateOf(PidImageLoader.peek(url))
    }
    var loading by remember(url, targetPx) {
        mutableStateOf(url != null && bitmap == null)
    }
    LaunchedEffect(url, targetPx) {
        if (url != null && bitmap == null) {
            bitmap = PidImageLoader.load(url, targetPx)
        }
        loading = false
    }
    Box(
        modifier = Modifier
            .size(size)
            .clip(shape)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        val image = bitmap
        when {
            image != null -> Image(
                bitmap = image.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
            loading -> LoadingIndicator(
                modifier = Modifier.size(20.dp),
                color = MaterialTheme.colorScheme.primary
            )
            else -> Text(
                text = fallback,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PidFallbackButtons(
    pid: Long,
    strings: PidUiStrings,
    onOpen: (PidTarget, Long, Long?) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        pidTargets(strings).forEach { (target, label) ->
            FilledTonalButton(
                onClick = { onOpen(target, pid, null) },
                shape = MaterialTheme.shapes.extraLarge,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}

private fun targetLabel(target: PidTarget, strings: PidUiStrings): String = when (target) {
    PidTarget.ILLUST -> strings.typeIllust
    PidTarget.NOVEL -> strings.typeNovel
    PidTarget.USER -> strings.typeUser
    PidTarget.ILLUST_SERIES -> strings.typeIllustSeries
    PidTarget.NOVEL_SERIES -> strings.typeNovelSeries
}

package com.pixiv.pauxv

import android.app.Activity
import android.content.Context
import android.content.res.Resources
import android.database.sqlite.SQLiteDatabase
import android.graphics.Bitmap
import android.util.Log
import android.view.ViewTreeObserver
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MotionScheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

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

internal data class HistoryWorkDetail(
    val title: String,
    val author: String,
    val thumbnailUrl: String?,
    val kind: String,
    val isR18: Boolean
)

/**
 * Slightly larger and heavier than the baseline M3 scale, as recommended by
 * Material 3 Expressive. Only the styles used by this screen are overridden.
 */
private val HistoryTypography = Typography(
    headlineSmall = TextStyle(
        fontSize = 26.sp,
        lineHeight = 32.sp,
        fontWeight = FontWeight.Bold,
        letterSpacing = 0.sp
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
    titleSmall = TextStyle(
        fontSize = 15.sp,
        lineHeight = 20.sp,
        fontWeight = FontWeight.SemiBold
    ),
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

private val HistoryLightColors = SettingsLightColors.copy(
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF4F2FA),
    surfaceContainer = Color(0xFFEEECF4),
    surfaceContainerHigh = Color(0xFFE8E6EE),
    surfaceContainerHighest = Color(0xFFE2E0E9)
)

private val HistoryDarkColors = SettingsDarkColors.copy(
    surfaceContainerLowest = Color(0xFF0C0D12),
    surfaceContainerLow = Color(0xFF191A20),
    surfaceContainer = Color(0xFF1D1E24),
    surfaceContainerHigh = Color(0xFF27282F),
    surfaceContainerHighest = Color(0xFF32333A)
)

@Composable
private fun HistoryTheme(content: @Composable () -> Unit) {
    MaterialExpressiveTheme(
        colorScheme = if (isSystemInDarkTheme()) HistoryDarkColors else HistoryLightColors,
        motionScheme = MotionScheme.expressive(),
        typography = HistoryTypography,
        shapes = SettingsShapes,
        content = content
    )
}

internal object LocalHistoryStore {
    private const val TAG = "PAuxiliary"
    private const val DB_NAME = "pixiv"
    private const val HOST_TABLE = "BROWSING_HISTORY"
    private const val MIRROR_TABLE = "PAUXV_BROWSING_HISTORY"
    private const val DEFAULT_LIMIT = 300

    fun load(context: Context): List<LocalHistoryEntry> {
        val dbFile = context.getDatabasePath(DB_NAME)
        if (!dbFile.exists()) return emptyList()

        val writable = runCatching {
            SQLiteDatabase.openDatabase(
                dbFile.path,
                null,
                SQLiteDatabase.OPEN_READWRITE
            )
        }.getOrNull()
        if (writable != null) {
            try {
                runCatching { ensureMirror(writable) }
                    .onFailure { Log.w(TAG, "History: mirror setup failed: ${it.message}") }
                query(writable, MIRROR_TABLE).takeIf { it.isNotEmpty() }?.let { return it }
                return query(writable, HOST_TABLE)
            } catch (e: Throwable) {
                Log.w(TAG, "History: local database read failed: ${e.message}")
            } finally {
                runCatching { writable.close() }
            }
        }

        val readonly = runCatching {
            SQLiteDatabase.openDatabase(
                dbFile.path,
                null,
                SQLiteDatabase.OPEN_READONLY
            )
        }.getOrNull() ?: return emptyList()
        return try {
            query(readonly, HOST_TABLE)
        } catch (e: Throwable) {
            Log.w(TAG, "History: readonly database read failed: ${e.message}")
            emptyList()
        } finally {
            runCatching { readonly.close() }
        }
    }

    /**
     * Pixiv deletes local rows after uploading them to its server. The mirror
     * table and triggers keep a copy so the local tab survives that cleanup.
     */
    private fun ensureMirror(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS $MIRROR_TABLE (" +
                "_id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "WORK_ID INTEGER NOT NULL, " +
                "USER_ID INTEGER, " +
                "VIEW_NAME TEXT, " +
                "DATA TEXT, " +
                "CONTENT_TYPE TEXT NOT NULL, " +
                "CREATED_AT INTEGER NOT NULL, " +
                "UNIQUE(WORK_ID, CONTENT_TYPE))"
        )
        db.execSQL(
            "CREATE TRIGGER IF NOT EXISTS PAUXV_HISTORY_INSERT " +
                "AFTER INSERT ON $HOST_TABLE WHEN NEW.WORK_ID IS NOT NULL BEGIN " +
                "INSERT OR REPLACE INTO $MIRROR_TABLE " +
                "(WORK_ID, USER_ID, VIEW_NAME, DATA, CONTENT_TYPE, CREATED_AT) " +
                "VALUES (NEW.WORK_ID, NEW.USER_ID, NEW.VIEW_NAME, NEW.DATA, " +
                "NEW.CONTENT_TYPE, NEW.CREATED_AT); END"
        )
        db.execSQL(
            "CREATE TRIGGER IF NOT EXISTS PAUXV_HISTORY_UPDATE " +
                "AFTER UPDATE ON $HOST_TABLE WHEN NEW.WORK_ID IS NOT NULL BEGIN " +
                "INSERT OR REPLACE INTO $MIRROR_TABLE " +
                "(WORK_ID, USER_ID, VIEW_NAME, DATA, CONTENT_TYPE, CREATED_AT) " +
                "VALUES (NEW.WORK_ID, NEW.USER_ID, NEW.VIEW_NAME, NEW.DATA, " +
                "NEW.CONTENT_TYPE, NEW.CREATED_AT); END"
        )
        // Import rows that predate the triggers.
        db.execSQL(
            "INSERT OR REPLACE INTO $MIRROR_TABLE " +
                "(WORK_ID, USER_ID, VIEW_NAME, DATA, CONTENT_TYPE, CREATED_AT) " +
                "SELECT WORK_ID, USER_ID, VIEW_NAME, DATA, CONTENT_TYPE, CREATED_AT " +
                "FROM $HOST_TABLE WHERE WORK_ID IS NOT NULL " +
                "AND CONTENT_TYPE IS NOT NULL ORDER BY CREATED_AT ASC"
        )
    }

    private fun query(db: SQLiteDatabase, table: String): List<LocalHistoryEntry> {
        val sql = "SELECT WORK_ID, USER_ID, VIEW_NAME, DATA, CONTENT_TYPE, CREATED_AT " +
            "FROM $table WHERE CONTENT_TYPE IN ('illust', 'manga', 'novel') " +
            "ORDER BY CREATED_AT DESC LIMIT ?"
        db.rawQuery(sql, arrayOf(DEFAULT_LIMIT.toString())).use { cursor ->
            val rows = ArrayList<LocalHistoryEntry>(cursor.count.coerceAtMost(DEFAULT_LIMIT))
            while (cursor.moveToNext()) {
                val workId = cursor.getLong(0)
                if (workId <= 0L) continue
                rows += LocalHistoryEntry(
                    workId = workId,
                    userId = if (cursor.isNull(1)) 0L else cursor.getLong(1),
                    viewName = if (cursor.isNull(2)) null else cursor.getString(2),
                    viewData = if (cursor.isNull(3)) null else cursor.getString(3),
                    contentType = cursor.getString(4),
                    createdAt = cursor.getLong(5)
                )
            }
            return rows
        }
    }
}

internal object LocalHistoryDetails {
    private val cache = ConcurrentHashMap<String, HistoryWorkDetail>()
    private val failed = ConcurrentHashMap.newKeySet<String>()
    private val semaphore = Semaphore(3)

    fun peek(entry: LocalHistoryEntry): HistoryWorkDetail? = cache[entry.key]

    suspend fun load(context: Context, entry: LocalHistoryEntry): HistoryWorkDetail? {
        cache[entry.key]?.let { return it }
        if (!failed.add(entry.key)) return null
        return runCatching {
            semaphore.withPermit {
                PidSearchClient.historyDetail(context, entry.contentType, entry.workId)
            }
        }.getOrNull()?.also { cache[entry.key] = it }
    }

    fun clearFailures() {
        failed.clear()
    }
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
                HistoryTheme {
                    HistoryModeBar(initialLocal = initialLocal, onSelect = onSelect)
                }
            }
        }
    }
}

internal fun createLocalHistoryView(
    activity: Activity,
    owner: SettingsComposeOwner,
    hostContext: Context,
    moduleResources: Resources,
    onOpen: (LocalHistoryEntry) -> Unit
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
                HistoryTheme {
                    LocalHistoryScreen(
                        context = moduleContext.applicationContext,
                        onOpen = onOpen
                    )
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
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (local) FontWeight.Medium else FontWeight.Bold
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
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (local) FontWeight.Bold else FontWeight.Medium
                )
            }
        }
    }
}

@Composable
private fun LocalHistoryScreen(
    context: Context,
    onOpen: (LocalHistoryEntry) -> Unit
) {
    var generation by remember { mutableIntStateOf(0) }
    var entries by remember { mutableStateOf<List<LocalHistoryEntry>?>(null) }
    var failed by remember { mutableStateOf(false) }
    val hostView = LocalView.current

    // Refresh after returning from a work detail page, which records a new
    // local history row.
    DisposableEffect(hostView) {
        val observer = hostView.viewTreeObserver
        val listener = ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
            if (hasFocus) generation++
        }
        observer.addOnWindowFocusChangeListener(listener)
        onDispose { observer.removeOnWindowFocusChangeListener(listener) }
    }

    LaunchedEffect(generation) {
        failed = false
        runCatching { withContext(Dispatchers.IO) { LocalHistoryStore.load(context) } }
            .onSuccess { entries = it }
            .onFailure { failed = true }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        val list = entries
        when {
            failed -> LocalHistoryMessage(
                title = stringResource(R.string.history_local_load_failed),
                action = stringResource(R.string.history_local_retry),
                onAction = { generation++ },
                badge = "!",
                isError = true
            )

            list == null -> LocalHistoryLoading()
            list.isEmpty() -> LocalHistoryMessage(
                title = stringResource(R.string.history_local_empty),
                body = stringResource(R.string.history_local_empty_hint)
            )

            else -> Column(modifier = Modifier.fillMaxSize()) {
                LocalHistoryHeader(
                    count = list.size,
                    onRefresh = {
                        LocalHistoryDetails.clearFailures()
                        generation++
                    }
                )
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(list, key = { it.key }) { entry ->
                        LocalHistoryRow(
                            context = context,
                            entry = entry,
                            retryToken = generation,
                            onOpen = onOpen,
                            modifier = Modifier.animateItem()
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalHistoryHeader(count: Int, onRefresh: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 16.dp, top = 6.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.history_local_title),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = stringResource(R.string.history_local_records, count) + " · " +
                    stringResource(R.string.history_local_hint),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(12.dp))
        FilledTonalButton(
            onClick = onRefresh,
            shape = MaterialTheme.shapes.extraLarge,
            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 10.dp)
        ) {
            Text(
                text = stringResource(R.string.history_local_refresh),
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun LocalHistoryLoading() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            ContainedLoadingIndicator()
            Spacer(Modifier.height(16.dp))
            Text(
                text = stringResource(R.string.history_local_loading),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun LocalHistoryMessage(
    title: String,
    body: String? = null,
    action: String? = null,
    onAction: (() -> Unit)? = null,
    badge: String = "0",
    isError: Boolean = false
) {
    val badgeContainer = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.primaryContainer
    }
    val badgeContent = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onPrimaryContainer
    }
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                modifier = Modifier.size(104.dp),
                shape = RoundedCornerShape(36.dp),
                color = badgeContainer
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(
                        text = badge,
                        style = MaterialTheme.typography.displayMedium,
                        fontWeight = FontWeight.Bold,
                        color = badgeContent
                    )
                }
            }
            Spacer(Modifier.height(24.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                textAlign = TextAlign.Center
            )
            if (body != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            if (action != null && onAction != null) {
                Spacer(Modifier.height(20.dp))
                FilledTonalButton(
                    onClick = onAction,
                    shape = MaterialTheme.shapes.extraLarge,
                    contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp)
                ) {
                    Text(
                        text = action,
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }
    }
}

@Composable
private fun LocalHistoryRow(
    context: Context,
    entry: LocalHistoryEntry,
    retryToken: Int,
    onOpen: (LocalHistoryEntry) -> Unit,
    modifier: Modifier = Modifier
) {
    var detail by remember(entry.key, retryToken) {
        mutableStateOf(LocalHistoryDetails.peek(entry))
    }
    var bitmap by remember(entry.key) { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(entry.key, retryToken) {
        if (detail == null) {
            detail = withContext(Dispatchers.IO) { LocalHistoryDetails.load(context, entry) }
        }
        val url = detail?.thumbnailUrl
        if (bitmap == null && !url.isNullOrBlank()) {
            bitmap = PidImageLoader.load(url, 240)
        }
    }

    val typeLabel = when (entry.contentType) {
        "manga" -> stringResource(R.string.history_type_manga)
        "novel" -> stringResource(R.string.novel)
        else -> stringResource(R.string.illust)
    }
    val title = detail?.title?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.history_local_unknown, entry.workId)
    val author = detail?.author?.takeIf { it.isNotBlank() } ?: typeLabel
    val time = remember(entry.createdAt) { formatHistoryTime(entry.createdAt) }
    val isR18 = detail?.isR18 == true
    val image = bitmap

    Card(
        onClick = { onOpen(entry) },
        modifier = modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(84.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center
            ) {
                if (image != null) {
                    Image(
                        bitmap = image.asImageBitmap(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Text(
                        text = typeLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (isR18) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(5.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(MaterialTheme.colorScheme.error)
                            .padding(horizontal = 5.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.history_r18),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    HistoryTypePill(typeLabel)
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = time,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = author,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun HistoryTypePill(text: String) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(9.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer
        )
    }
}

private fun formatHistoryTime(millis: Long): String {
    if (millis <= 0L) return ""
    val now = java.util.Calendar.getInstance()
    val then = java.util.Calendar.getInstance().apply { timeInMillis = millis }
    val pattern = if (now.get(java.util.Calendar.YEAR) == then.get(java.util.Calendar.YEAR)) {
        "MM-dd HH:mm"
    } else {
        "yyyy-MM-dd"
    }
    return SimpleDateFormat(pattern, Locale.getDefault()).format(Date(millis))
}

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
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
                ModuleSettingsTheme {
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
                ModuleSettingsTheme {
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HistoryModeBar(initialLocal: Boolean, onSelect: (Boolean) -> Unit) {
    var local by remember { mutableStateOf(initialLocal) }
    Surface(color = MaterialTheme.colorScheme.surface) {
        SingleChoiceSegmentedButtonRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            SegmentedButton(
                selected = !local,
                onClick = {
                    if (local) {
                        local = false
                        onSelect(false)
                    }
                },
                shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
                label = { Text(stringResource(R.string.history_tab_pixiv)) }
            )
            SegmentedButton(
                selected = local,
                onClick = {
                    if (!local) {
                        local = true
                        onSelect(true)
                    }
                },
                shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
                label = { Text(stringResource(R.string.history_tab_local)) }
            )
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
        entries = null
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
                onAction = { generation++ }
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
                    contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(list, key = { it.key }) { entry ->
                        LocalHistoryRow(
                            context = context,
                            entry = entry,
                            retryToken = generation,
                            onOpen = onOpen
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
            .padding(start = 16.dp, end = 8.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.history_local_records, count),
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        TextButton(onClick = onRefresh) {
            Text(stringResource(R.string.history_local_refresh))
        }
    }
}

@Composable
private fun LocalHistoryLoading() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator()
            Spacer(Modifier.height(12.dp))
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
    onAction: (() -> Unit)? = null
) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            modifier = Modifier.padding(horizontal = 32.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (body != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (action != null && onAction != null) {
                Spacer(Modifier.height(12.dp))
                TextButton(onClick = onAction) { Text(action) }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LocalHistoryRow(
    context: Context,
    entry: LocalHistoryEntry,
    retryToken: Int,
    onOpen: (LocalHistoryEntry) -> Unit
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
            bitmap = PidImageLoader.load(url, 220)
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
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        )
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(RoundedCornerShape(14.dp))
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
                            .padding(4.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(MaterialTheme.colorScheme.error)
                            .padding(horizontal = 4.dp, vertical = 1.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.history_r18),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = author,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = "$typeLabel · $time",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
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

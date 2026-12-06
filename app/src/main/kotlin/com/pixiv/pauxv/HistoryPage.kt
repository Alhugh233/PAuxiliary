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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ContainedLoadingIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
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
import androidx.compose.ui.text.style.TextAlign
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

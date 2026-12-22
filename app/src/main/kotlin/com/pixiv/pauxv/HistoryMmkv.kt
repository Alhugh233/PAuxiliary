package com.pixiv.pauxv

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.os.Build
import android.util.Log
import com.tencent.mmkv.MMKV
import com.tencent.mmkv.MMKVLogLevel
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.zip.ZipFile

/**
 * MMKV-backed local browsing history.
 *
 * Pixiv's own database is only used once to migrate rows written by older
 * module versions. New history rows are mirrored from the host's local-history
 * insert path into MMKV, so they survive Pixiv's post-upload cleanup.
 */
internal object HistoryMmkv {
    private const val TAG = "PAuxiliary"
    private const val MMKV_ID = "pauxv_local_history"
    private const val KEY_ENTRIES = "entries"
    private const val KEY_DELETED = "deleted"
    private const val KEY_LEGACY_IMPORTED = "legacy_imported"
    private const val MAX_ENTRIES = 300
    private const val MAX_DELETED = 300

    private var initialized = false
    private var kv: MMKV? = null
    private var rootDir: String? = null

    @Synchronized
    fun prepare(context: Context?, moduleApk: String): MMKV? {
        if (initialized) return kv
        initialized = true
        val app = context?.applicationContext ?: return null
        return runCatching {
            val dir = File(app.filesDir, "pauxv-history").apply { mkdirs() }
            val loader = object : MMKV.LibLoader {
                override fun loadLibrary(libName: String) {
                    val extracted = extractLibrary(app, moduleApk, libName)
                    if (extracted != null) {
                        System.load(extracted.absolutePath)
                    } else {
                        System.loadLibrary(libName)
                    }
                }
            }
            MMKV.initialize(app, dir.absolutePath, loader, MMKVLogLevel.LevelInfo)
            val instance = MMKV.mmkvWithID(MMKV_ID, MMKV.SINGLE_PROCESS_MODE)
            kv = instance
            rootDir = dir.absolutePath
            Log.i(TAG, "History: MMKV ready at ${dir.absolutePath}")
            instance
        }.onFailure {
            initialized = false
            kv = null
            Log.e(TAG, "History: MMKV init failed: ${it.message}", it)
        }.getOrNull()
    }

    @Synchronized
    fun load(context: Context?, moduleApk: String): List<LocalHistoryEntry> {
        val app = context?.applicationContext ?: return emptyList()
        val store = prepare(app, moduleApk)
        if (store == null) {
            Log.w(TAG, "History: MMKV unavailable, showing legacy rows")
            return readLegacy(app)
        }
        importLegacyOnce(app, store)
        val loaded = readEntries(store)
        val legacy = readLegacy(app)
        val deleted = readDeleted(store)
        val raw = (loaded + legacy)
            .sortedWith(compareByDescending<LocalHistoryEntry> { it.createdAt })
            .distinctBy { key(it.contentType, it.workId) }
            .take(MAX_ENTRIES)
        val merged = raw.filterNot { entry ->
            val deletedAt = deleted[key(entry.contentType, entry.workId)] ?: 0L
            deletedAt >= entry.createdAt
        }
        if (merged != loaded) {
            writeEntries(store, merged)
            if (merged.size > loaded.size) {
                Log.i(TAG, "History: merged ${legacy.size} SQLite rows into MMKV")
            }
        }
        Log.i(TAG, "History: MMKV load ${merged.size} rows")
        return merged
    }

    @Synchronized
    fun record(
        context: Context?,
        moduleApk: String,
        workId: Long,
        userId: Long,
        viewName: String?,
        viewData: String?,
        contentType: String,
        createdAt: Long
    ) {
        if (workId <= 0L || contentType.isBlank()) return
        val ctx = context ?: return
        val store = prepare(ctx, moduleApk) ?: return
        val entry = LocalHistoryEntry(
            workId = workId,
            userId = userId,
            viewName = viewName,
            viewData = viewData,
            contentType = contentType,
            createdAt = if (createdAt > 0L) createdAt else System.currentTimeMillis()
        )
        val entries = readEntries(store)
            .filterNot { it.workId == entry.workId && it.contentType == entry.contentType }
            .toMutableList()
        entries.add(0, entry)
        writeEntries(store, entries.take(MAX_ENTRIES))
        val deleted = readDeleted(store)
        val hadTombstone = if (entry.contentType == "novel") {
            deleted.remove("novel:${entry.workId}") != null
        } else {
            val a = deleted.remove("illust:${entry.workId}") != null
            val b = deleted.remove("manga:${entry.workId}") != null
            a || b
        }
        if (hadTombstone) writeDeleted(store, deleted)
        Log.i(TAG, "History: MMKV record ${entry.contentType}:${entry.workId}")
        CloudSyncScheduler.requestChangeSync(ctx, moduleApk)
    }

    /**
     * Mirror a host local-history model (6.208.0: ct0) without depending on
     * its class from the module. Field names b..g are stable for that build.
     */
    /** Replaces the stored list (and optionally tombstones) after a cloud merge. */
    @Synchronized
    fun replaceAll(
        context: Context?,
        moduleApk: String,
        entries: List<LocalHistoryEntry>,
        deleted: Map<String, Long>? = null
    ) {
        val store = prepare(context, moduleApk) ?: return
        val normalized = entries
            .filter { entry ->
                deleted?.get(key(entry.contentType, entry.workId))
                    ?.let { it >= entry.createdAt } != true
            }
            .filter { it.workId > 0L && it.contentType.isNotBlank() }
            .sortedWith(compareByDescending<LocalHistoryEntry> { it.createdAt })
            .distinctBy { key(it.contentType, it.workId) }
            .take(MAX_ENTRIES)
        writeEntries(store, normalized)
        if (deleted != null) writeDeleted(store, deleted)
        Log.i(TAG, "History: MMKV replaced with ${normalized.size} rows")
    }

    /** Removes a single work from local history and records a tombstone. */
    @Synchronized
    fun remove(
        context: Context?,
        moduleApk: String,
        workId: Long,
        novel: Boolean
    ): Boolean {
        if (workId <= 0L) return false
        val ctx = context?.applicationContext ?: return false
        val store = prepare(ctx, moduleApk)
        if (store != null) {
            val entries = readEntries(store)
            val remaining = entries.filterNot { entry ->
                entry.workId == workId &&
                    (if (novel) entry.contentType == "novel" else entry.contentType != "novel")
            }
            if (remaining.size != entries.size) writeEntries(store, remaining)
            val deleted = readDeleted(store)
            val now = System.currentTimeMillis()
            if (novel) {
                deleted["novel:$workId"] = now
            } else {
                deleted["illust:$workId"] = now
                deleted["manga:$workId"] = now
            }
            writeDeleted(store, deleted)
        }
        val legacyRemoved = deleteLegacy(ctx, workId, novel)
        val changed = store != null || legacyRemoved
        if (changed) {
            Log.i(TAG, "History: removed local history $workId (novel=$novel)")
            CloudSyncScheduler.requestChangeSync(ctx, moduleApk)
        }
        return changed
    }

    @Synchronized
    fun tombstones(context: Context?, moduleApk: String): Map<String, Long> {
        val app = context?.applicationContext ?: return emptyMap()
        val store = prepare(app, moduleApk) ?: return emptyMap()
        return readDeleted(store)
    }

    private fun key(contentType: String, workId: Long): String = "$contentType:$workId"

    private fun readDeleted(store: MMKV): MutableMap<String, Long> {
        val raw = store.decodeString(KEY_DELETED) ?: return HashMap()
        return runCatching {
            val obj = JSONObject(raw)
            val map = HashMap<String, Long>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                map[key] = obj.optLong(key)
            }
            map
        }.getOrDefault(HashMap<String, Long>())
    }

    private fun writeDeleted(store: MMKV, deleted: Map<String, Long>) {
        val trimmed = deleted.entries
            .sortedByDescending { it.value }
            .take(MAX_DELETED)
        val obj = JSONObject()
        for ((key, value) in trimmed) obj.put(key, value)
        store.encode(KEY_DELETED, obj.toString())
    }

    private fun deleteLegacy(context: Context, workId: Long, novel: Boolean): Boolean {
        val dbFile = context.getDatabasePath("pixiv")
        if (!dbFile.exists()) return false
        val db = runCatching {
            SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READWRITE)
        }.getOrNull() ?: return false
        var removed = false
        try {
            for (table in arrayOf("PAUXV_BROWSING_HISTORY", "BROWSING_HISTORY")) {
                val where = if (novel) {
                    "WORK_ID = ? AND CONTENT_TYPE = 'novel'"
                } else {
                    "WORK_ID = ? AND CONTENT_TYPE IN ('illust', 'manga')"
                }
                val count = runCatching {
                    db.delete(table, where, arrayOf(workId.toString()))
                }.getOrNull() ?: 0
                if (count > 0) removed = true
            }
        } finally {
            runCatching { db.close() }
        }
        return removed
    }

    /**
     * True when the object looks like Pixiv's BROWSING_HISTORY entity
     * (6.208.0: ct0 — Long workId/userId, String viewName/data/contentType,
     * long createdAt).
     */
    fun isHistoryModelClass(cls: Class<*>): Boolean {
        val fields = cls.declaredFields
        fun type(name: String) = fields.firstOrNull { it.name == name }?.type
        return type("b") == java.lang.Long::class.java &&
            type("c") == java.lang.Long::class.java &&
            type("f") == String::class.java &&
            type("g") == java.lang.Long.TYPE
    }

    fun isHistoryModel(model: Any): Boolean {
        if (!isHistoryModelClass(model.javaClass)) return false
        // The Room binder handles several entities; keep the semantic marker
        // from Pixiv's data-class toString to avoid recording unrelated rows.
        return runCatching { model.toString().startsWith("BrowsingHistoryDbModel(") }
            .getOrDefault(false)
    }

    fun record(context: Context?, moduleApk: String, model: Any) {
        runCatching {
            val fields = model.javaClass.declaredFields
            fun field(name: String) = fields.firstOrNull { it.name == name }
                ?.apply { isAccessible = true }
                ?.get(model)
            val workId = (field("b") as? Number)?.toLong() ?: return
            val userId = (field("c") as? Number)?.toLong() ?: 0L
            val viewName = field("d") as? String
            val viewData = field("e") as? String
            val contentType = field("f") as? String ?: return
            val createdAt = (field("g") as? Number)?.toLong() ?: System.currentTimeMillis()
            record(
                context = context,
                moduleApk = moduleApk,
                workId = workId,
                userId = userId,
                viewName = viewName,
                viewData = viewData,
                contentType = contentType,
                createdAt = createdAt
            )
        }.onFailure { Log.w(TAG, "History: MMKV model record failed: ${it.message}") }
    }

    private fun readEntries(store: MMKV): MutableList<LocalHistoryEntry> {
        val raw = store.decodeString(KEY_ENTRIES) ?: return mutableListOf()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val workId = obj.optLong("workId")
                    val contentType = obj.optString("contentType")
                    if (workId <= 0L || contentType.isBlank()) continue
                    add(
                        LocalHistoryEntry(
                            workId = workId,
                            userId = obj.optLong("userId"),
                            viewName = obj.optString("viewName").takeIf { it.isNotEmpty() },
                            viewData = obj.optString("data").takeIf { it.isNotEmpty() },
                            contentType = contentType,
                            createdAt = obj.optLong("createdAt")
                        )
                    )
                }
            }.toMutableList()
        }.getOrElse {
            Log.w(TAG, "History: MMKV decode failed: ${it.message}")
            mutableListOf()
        }
    }

    private fun writeEntries(store: MMKV, entries: List<LocalHistoryEntry>) {
        val array = JSONArray()
        for (entry in entries) {
            array.put(
                JSONObject()
                    .put("workId", entry.workId)
                    .put("userId", entry.userId)
                    .put("viewName", entry.viewName ?: "")
                    .put("data", entry.viewData ?: "")
                    .put("contentType", entry.contentType)
                    .put("createdAt", entry.createdAt)
            )
        }
        store.encode(KEY_ENTRIES, array.toString())
    }

    private fun importLegacyOnce(context: Context, store: MMKV) {
        if (store.decodeBool(KEY_LEGACY_IMPORTED, false)) return
        runCatching {
            val legacy = readLegacy(context)
            if (legacy.isNotEmpty()) {
                val merged = (readEntries(store) + legacy)
                    .sortedWith(compareByDescending<LocalHistoryEntry> { it.createdAt })
                    .distinctBy { "${it.contentType}:${it.workId}" }
                    .take(MAX_ENTRIES)
                writeEntries(store, merged)
                Log.i(TAG, "History: imported ${legacy.size} legacy rows into MMKV")
            }
            store.encode(KEY_LEGACY_IMPORTED, true)
        }.onFailure { Log.w(TAG, "History: legacy import failed: ${it.message}") }
    }

    private fun readLegacy(context: Context): List<LocalHistoryEntry> {
        val dbFile = context.getDatabasePath("pixiv")
        if (!dbFile.exists()) return emptyList()
        val db = runCatching {
            SQLiteDatabase.openDatabase(dbFile.path, null, SQLiteDatabase.OPEN_READONLY)
        }.getOrNull() ?: return emptyList()
        try {
            for (table in arrayOf("PAUXV_BROWSING_HISTORY", "BROWSING_HISTORY")) {
                val rows = runCatching { queryLegacy(db, table) }.getOrNull()
                if (!rows.isNullOrEmpty()) return rows
            }
            return emptyList()
        } finally {
            runCatching { db.close() }
        }
    }

    private fun queryLegacy(db: SQLiteDatabase, table: String): List<LocalHistoryEntry> {
        val sql = "SELECT WORK_ID, USER_ID, VIEW_NAME, DATA, CONTENT_TYPE, CREATED_AT " +
            "FROM $table WHERE CONTENT_TYPE IN ('illust', 'manga', 'novel') " +
            "ORDER BY CREATED_AT DESC LIMIT $MAX_ENTRIES"
        db.rawQuery(sql, null).use { cursor ->
            val rows = ArrayList<LocalHistoryEntry>()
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

    private fun extractLibrary(context: Context, moduleApk: String, name: String): File? {
        if (moduleApk.isBlank()) return null
        return runCatching {
            ZipFile(moduleApk).use { zip ->
                for (abi in Build.SUPPORTED_ABIS) {
                    val entry = zip.getEntry("lib/$abi/lib$name.so") ?: continue
                    val dir = File(context.codeCacheDir, "pauxv-mmkv/$abi").apply { mkdirs() }
                    val target = File(dir, "lib$name.so")
                    if (!target.exists() || target.length() != entry.size) {
                        target.delete()
                        zip.getInputStream(entry).use { input ->
                            target.outputStream().use { output -> input.copyTo(output) }
                        }
                    }
                    target.setReadable(true, false)
                    target.setExecutable(true, false)
                    target.setWritable(false, false)
                    return target
                }
            }
            null
        }.getOrElse {
            Log.w(TAG, "History: MMKV library extract failed ($name): ${it.message}")
            null
        }
    }
}

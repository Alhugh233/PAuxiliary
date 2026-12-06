package com.pixiv.pauxv

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

private const val TAG = "PAuxiliary"
private const val API_BASE = "https://api.github.com"
private const val ARCHIVE_APP = "PAuxiliary"
private const val ARCHIVE_SCHEMA = 1
private const val MAX_CLOUD_ENTRIES = 300
private const val OPEN_SYNC_DEBOUNCE_MS = 10L * 60L * 1000L

internal enum class CloudSyncCode {
    SUCCESS,
    NOT_CONFIGURED,
    NO_TOKEN,
    AUTH_FAILED,
    RATE_LIMITED,
    NETWORK_ERROR,
    REMOTE_INVALID,
    CONFLICT,
    BUSY,
    UNKNOWN
}

internal data class CloudSyncResult(
    val code: CloudSyncCode,
    val uploaded: Int = 0,
    val downloaded: Int = 0,
    val detail: String? = null,
    val rateLimitUntil: Long = 0L
)

internal data class CloudSyncState(
    val running: Boolean = false,
    val code: CloudSyncCode? = null,
    val uploaded: Int = 0,
    val downloaded: Int = 0,
    val detail: String? = null,
    val rateLimitUntil: Long = 0L
)

/**
 * Local-first browsing-history sync. The local MMKV list and the remote file
 * are merged by (contentType, workId), keeping the newest record for each
 * work. Nothing is overwritten unless both sides were read successfully.
 */
internal object HistoryCloudSync {
    private val executor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "pauxv-cloud-sync").apply { isDaemon = true }
    }
    private val mainHandler = Handler(Looper.getMainLooper())
    private val running = AtomicBoolean(false)
    private val listeners = CopyOnWriteArrayList<(CloudSyncState) -> Unit>()

    @Volatile
    private var state = CloudSyncState()

    fun currentState(): CloudSyncState = state

    fun addListener(listener: (CloudSyncState) -> Unit) {
        listeners.add(listener)
        listener(state)
    }

    fun removeListener(listener: (CloudSyncState) -> Unit) {
        listeners.remove(listener)
    }

    fun isConfigured(context: Context): Boolean {
        val parts = ModulePrefs.cloudOwnerRepo(context).split('/')
        return parts.size == 2 &&
            parts.all { it.isNotBlank() } &&
            CloudTokenStore.hasToken(context)
    }

    fun isRateLimited(context: Context): Boolean {
        return ModulePrefs.cloudRateLimitUntil(context) > System.currentTimeMillis()
    }

    fun sync(
        context: Context?,
        moduleApk: String,
        reason: String,
        callback: ((CloudSyncResult) -> Unit)? = null
    ) {
        val app = context?.applicationContext
        if (app == null) {
            callback?.invoke(CloudSyncResult(CloudSyncCode.UNKNOWN, detail = "no context"))
            return
        }
        executor.execute {
            val result = runCatching { syncBlocking(app, moduleApk, reason) }
                .getOrElse { error ->
                    Log.e(TAG, "Cloud: sync crashed", error)
                    CloudSyncResult(CloudSyncCode.UNKNOWN, detail = error.message)
                }
            callback?.let { cb -> mainHandler.post { cb(result) } }
        }
    }

    fun syncBlocking(context: Context, moduleApk: String, reason: String): CloudSyncResult {
        if (!running.compareAndSet(false, true)) {
            return CloudSyncResult(CloudSyncCode.BUSY, detail = "already running")
        }
        publish(CloudSyncState(running = true))
        val result = try {
            Log.i(TAG, "Cloud: sync start ($reason)")
            doSync(context.applicationContext, moduleApk)
        } catch (error: Throwable) {
            toFailure(context, moduleApk, error)
        } finally {
            running.set(false)
        }
        publish(
            CloudSyncState(
                running = false,
                code = result.code,
                uploaded = result.uploaded,
                downloaded = result.downloaded,
                detail = result.detail,
                rateLimitUntil = result.rateLimitUntil
            )
        )
        Log.i(
            TAG,
            "Cloud: sync end ${result.code} up=${result.uploaded} down=${result.downloaded}"
        )
        return result
    }

    private fun doSync(context: Context, moduleApk: String): CloudSyncResult {
        val ownerRepo = ModulePrefs.cloudOwnerRepo(context).trim()
        val repoParts = ownerRepo.split('/')
        if (repoParts.size != 2 || repoParts.any { it.isBlank() }) {
            return CloudSyncResult(CloudSyncCode.NOT_CONFIGURED)
        }
        val token = CloudTokenStore.load(context)
            ?: return CloudSyncResult(CloudSyncCode.NO_TOKEN)
        if (token.isBlank()) return CloudSyncResult(CloudSyncCode.NO_TOKEN)
        if (isRateLimited(context)) {
            return CloudSyncResult(
                CloudSyncCode.RATE_LIMITED,
                rateLimitUntil = ModulePrefs.cloudRateLimitUntil(context)
            )
        }

        val branch = ModulePrefs.cloudBranch(context)
        val path = ModulePrefs.cloudPath(context)
        val client = GitHubClient(token)
        val local = HistoryMmkv.load(context, moduleApk).take(MAX_CLOUD_ENTRIES)

        var remote = client.get(ownerRepo, path, branch)
        var merged = merge(local, remote?.let { parseArchive(it.content) } ?: emptyList())
        var remoteSha = remote?.sha
        var attempts = 0

        // Only write when the local side contributes something. A pull-only
        // sync (downloaded > 0, uploaded == 0) must not create a commit.
        while (merged.uploaded > 0) {
            val payload = archiveJson(context, merged.entries)
            try {
                remoteSha = client.put(ownerRepo, path, branch, payload, remoteSha)
                break
            } catch (conflict: GitHubConflictException) {
                if (attempts++ >= 1) throw conflict
                Log.i(TAG, "Cloud: remote changed, re-merging")
                remote = client.get(ownerRepo, path, branch)
                merged = merge(local, remote?.let { parseArchive(it.content) } ?: emptyList())
                remoteSha = remote?.sha
            }
        }

        ModulePrefs.setCloudLastSyncAt(context, System.currentTimeMillis())
        ModulePrefs.setCloudLastSha(context, remoteSha)

        if (merged.downloaded > 0) {
            // Re-read before writing so history recorded while the request was
            // in flight is not lost.
            val latestLocal = HistoryMmkv.load(context, moduleApk)
            val finalEntries = merge(latestLocal, merged.entries).entries
            HistoryMmkv.replaceAll(context, moduleApk, finalEntries)
            mainHandler.post { HistoryBackendRegistry.reloadLocalHistory() }
        }
        return CloudSyncResult(
            CloudSyncCode.SUCCESS,
            uploaded = merged.uploaded,
            downloaded = merged.downloaded
        )
    }

    private fun toFailure(context: Context, moduleApk: String, error: Throwable): CloudSyncResult {
        return when (error) {
            is GitHubAuthException -> {
                Log.w(TAG, "Cloud: token rejected")
                ModulePrefs.setCloudAutoEnabled(context, false)
                ModulePrefs.setCloudPeriodicEnabled(context, false)
                CloudSyncScheduler.refresh(context, moduleApk)
                CloudSyncResult(CloudSyncCode.AUTH_FAILED)
            }
            is GitHubRateLimitException -> {
                val until = if (error.resetAt > 0) error.resetAt else
                    System.currentTimeMillis() + 15L * 60L * 1000L
                ModulePrefs.setCloudRateLimitUntil(context, until)
                CloudSyncScheduler.retryAfter(context, moduleApk, until)
                Log.w(TAG, "Cloud: rate limited until $until")
                CloudSyncResult(CloudSyncCode.RATE_LIMITED, rateLimitUntil = until)
            }
            is RemoteInvalidException -> {
                Log.w(TAG, "Cloud: remote archive is invalid")
                CloudSyncResult(CloudSyncCode.REMOTE_INVALID)
            }
            is GitHubConflictException -> {
                Log.w(TAG, "Cloud: unresolved conflict")
                CloudSyncResult(CloudSyncCode.CONFLICT, detail = error.message)
            }
            is IOException -> {
                Log.w(TAG, "Cloud: network error: ${error.message}")
                CloudSyncResult(CloudSyncCode.NETWORK_ERROR, detail = error.message)
            }
            else -> {
                Log.w(TAG, "Cloud: sync failed", error)
                CloudSyncResult(CloudSyncCode.UNKNOWN, detail = error.message)
            }
        }
    }

    private fun publish(next: CloudSyncState) {
        state = next
        mainHandler.post {
            for (listener in listeners) {
                runCatching { listener(next) }
            }
        }
    }

    private data class MergeResult(
        val entries: List<LocalHistoryEntry>,
        val uploaded: Int,
        val downloaded: Int
    )

    private fun merge(
        local: List<LocalHistoryEntry>,
        remote: List<LocalHistoryEntry>
    ): MergeResult {
        val localMap = local.associateBy { key(it) }
        val remoteMap = remote.associateBy { key(it) }
        val merged = ArrayList<LocalHistoryEntry>(localMap.size + remoteMap.size)
        var uploaded = 0
        var downloaded = 0
        val keys = LinkedHashSet<String>()
        keys.addAll(localMap.keys)
        keys.addAll(remoteMap.keys)
        for (key in keys) {
            val left = localMap[key]
            val right = remoteMap[key]
            when {
                left == null && right != null -> {
                    merged += right
                    downloaded++
                }
                right == null && left != null -> {
                    merged += left
                    uploaded++
                }
                left != null && right != null -> {
                    if (left.createdAt > right.createdAt) {
                        merged += left
                        uploaded++
                    } else if (right.createdAt > left.createdAt) {
                        merged += right
                        downloaded++
                    } else {
                        merged += if (richness(left) >= richness(right)) left else right
                    }
                }
            }
        }
        merged.sortWith(compareByDescending { it.createdAt })
        return MergeResult(merged.take(MAX_CLOUD_ENTRIES), uploaded, downloaded)
    }

    private fun key(entry: LocalHistoryEntry): String =
        "${entry.contentType}:${entry.workId}"

    private fun richness(entry: LocalHistoryEntry): Int {
        return (entry.viewName?.length ?: 0) + (entry.viewData?.length ?: 0)
    }

    private fun archiveJson(context: Context, entries: List<LocalHistoryEntry>): String {
        val root = JSONObject()
            .put("app", ARCHIVE_APP)
            .put("schema", ARCHIVE_SCHEMA)
            .put("updatedAt", System.currentTimeMillis())
            .put("deviceId", ModulePrefs.cloudDeviceId(context))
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
        root.put("entries", array)
        return root.toString()
    }

    private fun parseArchive(text: String): List<LocalHistoryEntry> {
        if (text.isBlank()) return emptyList()
        val root = runCatching { JSONObject(text) }.getOrNull()
            ?: throw RemoteInvalidException()
        if (root.optString("app") != ARCHIVE_APP) throw RemoteInvalidException()
        val schema = root.optInt("schema", 0)
        if (schema <= 0 || schema > ARCHIVE_SCHEMA) throw RemoteInvalidException()
        val array = root.optJSONArray("entries") ?: return emptyList()
        val entries = ArrayList<LocalHistoryEntry>(array.length())
        for (index in 0 until array.length()) {
            val obj = array.optJSONObject(index) ?: continue
            val workId = obj.optLong("workId")
            val contentType = obj.optString("contentType")
            if (workId <= 0L || contentType.isBlank()) continue
            entries += LocalHistoryEntry(
                workId = workId,
                userId = obj.optLong("userId"),
                viewName = obj.optString("viewName").takeIf { it.isNotEmpty() },
                viewData = obj.optString("data").takeIf { it.isNotEmpty() },
                contentType = contentType,
                createdAt = obj.optLong("createdAt")
            )
        }
        return entries
    }
}

/** Decides when automatic sync may run. Periodic work lives only while Pixiv is alive. */
internal object CloudSyncScheduler {
    private val executor = Executors.newSingleThreadScheduledExecutor { runnable ->
        Thread(runnable, "pauxv-cloud-periodic").apply { isDaemon = true }
    }
    private var periodic: ScheduledFuture<*>? = null

    @Volatile
    private var autoStarted = false

    @Volatile
    private var lastOpenSync = 0L

    private var pendingChange: ScheduledFuture<*>? = null

    fun start(context: Context, moduleApk: String) {
        val app = context.applicationContext
        refresh(app, moduleApk)
        if (autoStarted) return
        autoStarted = true
        if (ModulePrefs.cloudAutoEnabled(app) && HistoryCloudSync.isConfigured(app)) {
            executor.execute {
                runCatching { HistoryCloudSync.syncBlocking(app, moduleApk, "startup") }
                    .onFailure { Log.w(TAG, "Cloud: startup sync failed: ${it.message}") }
            }
        }
    }

    fun refresh(context: Context, moduleApk: String) {
        val app = context.applicationContext
        synchronized(this) {
            periodic?.cancel(false)
            periodic = null
            val enabled = ModulePrefs.cloudPeriodicEnabled(app) &&
                HistoryCloudSync.isConfigured(app)
            if (!enabled) return
            periodic = executor.scheduleWithFixedDelay(
                {
                    if (!HistoryCloudSync.isRateLimited(app)) {
                        runCatching {
                            HistoryCloudSync.syncBlocking(app, moduleApk, "periodic")
                        }.onFailure {
                            Log.w(TAG, "Cloud: periodic sync failed: ${it.message}")
                        }
                    }
                },
                10L,
                ModulePrefs.CLOUD_PERIODIC_INTERVAL_MINUTES,
                TimeUnit.MINUTES
            )
        }
    }

    /** Debounced trigger after a new local history row is recorded. */
    fun requestChangeSync(context: Context, moduleApk: String) {
        val app = context.applicationContext
        if (!ModulePrefs.cloudAutoEnabled(app) || !HistoryCloudSync.isConfigured(app)) return
        if (HistoryCloudSync.isRateLimited(app)) return
        synchronized(this) {
            pendingChange?.cancel(false)
            pendingChange = executor.schedule(
                {
                    if (ModulePrefs.cloudAutoEnabled(app)) {
                        runCatching {
                            HistoryCloudSync.syncBlocking(app, moduleApk, "change")
                        }.onFailure {
                            Log.w(TAG, "Cloud: change sync failed: ${it.message}")
                        }
                    }
                },
                30L,
                TimeUnit.SECONDS
            )
        }
    }

    fun retryAfter(context: Context, moduleApk: String, until: Long) {
        val app = context.applicationContext
        val delay = (until - System.currentTimeMillis()).coerceAtLeast(60_000L)
        executor.schedule(
            {
                if (ModulePrefs.cloudAutoEnabled(app) ||
                    ModulePrefs.cloudPeriodicEnabled(app)
                ) {
                    runCatching {
                        HistoryCloudSync.syncBlocking(app, moduleApk, "rate-limit-retry")
                    }.onFailure {
                        Log.w(TAG, "Cloud: rate-limit retry failed: ${it.message}")
                    }
                }
            },
            delay,
            TimeUnit.MILLISECONDS
        )
    }

    fun requestOpenSync(context: Context, moduleApk: String) {
        val app = context.applicationContext
        if (!ModulePrefs.cloudAutoEnabled(app) || !HistoryCloudSync.isConfigured(app)) return
        if (HistoryCloudSync.isRateLimited(app)) return
        val now = System.currentTimeMillis()
        if (now - lastOpenSync < OPEN_SYNC_DEBOUNCE_MS) return
        lastOpenSync = now
        executor.execute {
            runCatching { HistoryCloudSync.syncBlocking(app, moduleApk, "open") }
                .onFailure { Log.w(TAG, "Cloud: open sync failed: ${it.message}") }
        }
    }
}

private class RemoteInvalidException : Exception("remote archive invalid")

private class GitHubAuthException : Exception("github auth failed")

private class GitHubRateLimitException(val resetAt: Long) : Exception("github rate limited")

private class GitHubConflictException(message: String) : Exception(message)

private class CloudHttpException(
    val status: Int,
    message: String
) : Exception(message)

private data class RemoteFile(
    val content: String,
    val sha: String?
)

private class GitHubClient(private val token: String) {

    fun get(ownerRepo: String, path: String, branch: String): RemoteFile? {
        val url = contentsUrl(ownerRepo, path, branch)
        val response = execute("GET", url, null)
        when (response.status) {
            200 -> {
                val json = JSONObject(response.body)
                val encoding = json.optString("encoding")
                if (encoding.isNotEmpty() && encoding != "base64") {
                    throw CloudHttpException(response.status, "unsupported encoding")
                }
                val encoded = json.optString("content")
                val bytes = if (encoded.isBlank()) {
                    ByteArray(0)
                } else {
                    runCatching { Base64.decode(encoded, Base64.DEFAULT) }
                        .getOrElse { throw RemoteInvalidException() }
                }
                val sha = json.optString("sha").takeIf { it.isNotBlank() }
                return RemoteFile(String(bytes, Charsets.UTF_8), sha)
            }
            404 -> return null
            else -> fail(response)
        }
    }

    fun put(
        ownerRepo: String,
        path: String,
        branch: String,
        content: String,
        sha: String?
    ): String? {
        val body = JSONObject()
            .put("message", "PAuxiliary history sync")
            .put(
                "content",
                Base64.encodeToString(content.toByteArray(Charsets.UTF_8), Base64.NO_WRAP)
            )
            .put("branch", branch)
        if (!sha.isNullOrBlank()) body.put("sha", sha)
        val response = execute("PUT", contentsUrl(ownerRepo, path, ""), body.toString())
        if (response.status == 200 || response.status == 201) {
            return runCatching {
                JSONObject(response.body).optJSONObject("content")?.optString("sha")
            }.getOrNull()?.takeIf { it.isNotBlank() }
        }
        fail(response)
    }

    private fun fail(response: HttpResponse): Nothing {
        val message = runCatching {
            JSONObject(response.body).optString("message")
        }.getOrNull().takeUnless { it.isNullOrBlank() }
            ?: "HTTP ${response.status}"
        when {
            response.status == 401 -> throw GitHubAuthException()
            response.status == 403 || response.status == 429 -> {
                val remaining = response.headers["x-ratelimit-remaining"]?.toLongOrNull()
                val reset = response.headers["x-ratelimit-reset"]?.toLongOrNull() ?: 0L
                if (remaining == 0L || message.contains("rate limit", ignoreCase = true)) {
                    throw GitHubRateLimitException(reset * 1000L)
                }
                throw CloudHttpException(response.status, message)
            }
            response.status == 404 -> throw CloudHttpException(response.status, message)
            response.status == 409 -> throw GitHubConflictException(message)
            else -> throw CloudHttpException(response.status, message)
        }
    }

    private fun execute(method: String, url: String, body: String?): HttpResponse {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.instanceFollowRedirects = true
            connection.setRequestProperty("Authorization", "Bearer $token")
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
            connection.setRequestProperty("User-Agent", "PAuxiliary-CloudSync")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty(
                    "Content-Type",
                    "application/json; charset=utf-8"
                )
                connection.outputStream.use { output ->
                    output.write(body.toByteArray(Charsets.UTF_8))
                }
            }
            val status = connection.responseCode
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
            val headers = HashMap<String, String>()
            for (name in arrayOf("X-RateLimit-Remaining", "X-RateLimit-Reset")) {
                connection.getHeaderField(name)?.let { headers[name.lowercase()] = it }
            }
            return HttpResponse(status, text, headers)
        } finally {
            connection.disconnect()
        }
    }

    private fun contentsUrl(ownerRepo: String, path: String, branch: String): String {
        val parts = ownerRepo.split('/', limit = 2)
        val owner = parts[0].trim()
        val repo = parts.getOrElse(1) { "" }.trim()
        val encodedPath = path.trim().trimStart('/').split('/')
            .filter { it.isNotEmpty() }
            .joinToString("/") { Uri.encode(it) }
        val ref = if (branch.isBlank()) "" else "?ref=" + Uri.encode(branch)
        return "$API_BASE/repos/${Uri.encode(owner)}/${Uri.encode(repo)}/contents/$encodedPath$ref"
    }
}

private data class HttpResponse(
    val status: Int,
    val body: String,
    val headers: Map<String, String>
)

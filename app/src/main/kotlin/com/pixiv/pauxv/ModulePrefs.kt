package com.pixiv.pauxv

import android.content.Context
import android.content.SharedPreferences

internal object ModulePrefs {
    private const val NAME = "pixiv_advance_search_module"
    private const val KEY_BADGES = "special_badges"
    private const val KEY_BLUR_COVERS = "blur_covers"
    private const val KEY_BLUR_DETAIL = "blur_detail"
    private const val KEY_BLUR_RADIUS = "blur_radius"
    private const val KEY_M3E_DIALOGS = "m3e_dialogs"
    private const val KEY_UNLOCK_HISTORY = "unlock_history"
    private const val KEY_AD_BLOCK = "ad_block"
    private const val KEY_CLOUD_OWNER_REPO = "cloud_owner_repo"
    private const val KEY_CLOUD_BRANCH = "cloud_branch"
    private const val KEY_CLOUD_PATH = "cloud_path"
    private const val KEY_CLOUD_AUTO = "cloud_auto"
    private const val KEY_CLOUD_PERIODIC = "cloud_periodic"
    private const val KEY_CLOUD_LAST_SYNC = "cloud_last_sync"
    private const val KEY_CLOUD_LAST_SHA = "cloud_last_sha"
    private const val KEY_CLOUD_DEVICE_ID = "cloud_device_id"
    private const val KEY_CLOUD_RATE_LIMIT_UNTIL = "cloud_rate_limit_until"

    const val MIN_BLUR_RADIUS = 5
    const val MAX_BLUR_RADIUS = 50
    const val DEFAULT_BLUR_RADIUS = 24
    const val DEFAULT_CLOUD_BRANCH = "main"
    const val DEFAULT_CLOUD_PATH = "pauxv/history-v1.json"
    const val CLOUD_PERIODIC_INTERVAL_MINUTES = 6L * 60L

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun specialBadges(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BADGES, true)

    fun setSpecialBadges(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_BADGES, value).apply()
    }

    fun blurCovers(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BLUR_COVERS, true)

    fun setBlurCovers(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_BLUR_COVERS, value).apply()
    }

    fun blurDetail(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BLUR_DETAIL, true)

    fun setBlurDetail(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_BLUR_DETAIL, value).apply()
    }

    fun blurRadius(context: Context): Int =
        prefs(context)
            .getInt(KEY_BLUR_RADIUS, DEFAULT_BLUR_RADIUS)
            .coerceIn(MIN_BLUR_RADIUS, MAX_BLUR_RADIUS)

    fun setBlurRadius(context: Context, value: Int) {
        prefs(context)
            .edit()
            .putInt(KEY_BLUR_RADIUS, value.coerceIn(MIN_BLUR_RADIUS, MAX_BLUR_RADIUS))
            .apply()
    }

    /**
     * Read once at process start / first dialog; changing it requires a Pixiv
     * restart because the dialog hooks and the cached value are installed then.
     */
    fun m3eDialogs(context: Context): Boolean =
        prefs(context).getBoolean(KEY_M3E_DIALOGS, false)

    fun setM3eDialogs(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_M3E_DIALOGS, value).apply()
    }

    fun unlockHistory(context: Context): Boolean =
        prefs(context).getBoolean(KEY_UNLOCK_HISTORY, true)

    fun setUnlockHistory(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_UNLOCK_HISTORY, value).apply()
    }

    fun adBlock(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AD_BLOCK, true)

    fun setAdBlock(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_AD_BLOCK, value).apply()
    }

    // ---- GitHub cloud sync ------------------------------------------------

    fun cloudOwnerRepo(context: Context): String =
        prefs(context).getString(KEY_CLOUD_OWNER_REPO, "").orEmpty()

    fun setCloudOwnerRepo(context: Context, value: String) {
        prefs(context).edit().putString(KEY_CLOUD_OWNER_REPO, value.trim()).apply()
    }

    fun cloudBranch(context: Context): String =
        prefs(context).getString(KEY_CLOUD_BRANCH, DEFAULT_CLOUD_BRANCH)
            .orEmpty()
            .ifBlank { DEFAULT_CLOUD_BRANCH }

    fun setCloudBranch(context: Context, value: String) {
        prefs(context).edit()
            .putString(KEY_CLOUD_BRANCH, value.trim().ifBlank { DEFAULT_CLOUD_BRANCH })
            .apply()
    }

    fun cloudPath(context: Context): String =
        prefs(context).getString(KEY_CLOUD_PATH, DEFAULT_CLOUD_PATH)
            .orEmpty()
            .ifBlank { DEFAULT_CLOUD_PATH }

    fun setCloudPath(context: Context, value: String) {
        prefs(context).edit()
            .putString(KEY_CLOUD_PATH, value.trim().trimStart('/').ifBlank { DEFAULT_CLOUD_PATH })
            .apply()
    }

    fun cloudAutoEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CLOUD_AUTO, false)

    fun setCloudAutoEnabled(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_CLOUD_AUTO, value).apply()
    }

    fun cloudPeriodicEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_CLOUD_PERIODIC, false)

    fun setCloudPeriodicEnabled(context: Context, value: Boolean) {
        prefs(context).edit().putBoolean(KEY_CLOUD_PERIODIC, value).apply()
    }

    fun cloudLastSyncAt(context: Context): Long =
        prefs(context).getLong(KEY_CLOUD_LAST_SYNC, 0L)

    fun setCloudLastSyncAt(context: Context, value: Long) {
        prefs(context).edit().putLong(KEY_CLOUD_LAST_SYNC, value).apply()
    }

    fun cloudLastSha(context: Context): String =
        prefs(context).getString(KEY_CLOUD_LAST_SHA, "").orEmpty()

    fun setCloudLastSha(context: Context, value: String?) {
        prefs(context).edit().putString(KEY_CLOUD_LAST_SHA, value.orEmpty()).apply()
    }

    @Synchronized
    fun cloudDeviceId(context: Context): String {
        val store = prefs(context)
        store.getString(KEY_CLOUD_DEVICE_ID, null)
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }
        val id = java.util.UUID.randomUUID().toString()
        store.edit().putString(KEY_CLOUD_DEVICE_ID, id).apply()
        return id
    }

    fun cloudRateLimitUntil(context: Context): Long =
        prefs(context).getLong(KEY_CLOUD_RATE_LIMIT_UNTIL, 0L)

    fun setCloudRateLimitUntil(context: Context, value: Long) {
        prefs(context).edit().putLong(KEY_CLOUD_RATE_LIMIT_UNTIL, value).apply()
    }
}

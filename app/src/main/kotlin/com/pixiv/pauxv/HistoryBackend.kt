package com.pixiv.pauxv

import android.app.Activity
import android.util.Log
import android.view.View
import android.view.ViewGroup
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.lang.reflect.ParameterizedType
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.luckypray.dexkit.DexKitBridge

internal object HistoryBackendRegistry {
    @Volatile
    var controller: HistoryBackendController? = null

    /**
     * Set by ModuleMain so the controller can hook the native adapter's
     * insert methods without knowing their obfuscated class ahead of time.
     */
    @Volatile
    var hookMethod: ((Method) -> Unit)? = null

    /** Adapter classes whose insert methods already carry our hook. */
    val hookedAdapterClasses = HashSet<String>()

    fun onAdapterSet(view: View?, adapter: Any?): Any? {
        return controller?.onAdapterSet(view, adapter)
    }

    /** True while the host adapter is showing local data and must not append server rows. */
    fun onAppend(adapter: Any?): Boolean {
        return controller?.shouldBlockAppend(adapter) == true
    }

    /** Reload MMKV after a cloud merge while the history page is open. */
    fun reloadLocalHistory() {
        controller?.reloadLocal()
    }

    fun canDeleteLocalHistory(activity: Activity, work: Any): Boolean {
        return controller?.canDeleteLocal(activity, work) == true
    }

    fun deleteLocalHistoryWork(work: Any): Boolean {
        return controller?.deleteLocalWork(work) == true
    }
}

/**
 * Swaps the data backend of Pixiv's existing history list without replacing its
 * native UI. The controller never builds its own adapter: it reuses the
 * adapter instance the host fragment created, keeps a snapshot of the server
 * rows, and repopulates those same lists from MMKV while local mode is active.
 */
internal class HistoryBackendController(
    private val activity: Activity,
    private val classLoader: ClassLoader,
    private val bridge: DexKitBridge?,
    private val moduleApk: String,
    private val container: ViewGroup
) {
    @Volatile
    private var local = false

    @Volatile
    private var localReady = false

    @Volatile
    private var loading = false

    private val historyViews = Collections.newSetFromMap(WeakHashMap<View, Boolean>())
    private val officialAdapters = WeakHashMap<View, Any>()
    private val snapshots = WeakHashMap<Any, AdapterSnapshot>()
    private val localApplied = Collections.newSetFromMap(WeakHashMap<Any, Boolean>())

    @Volatile
    private var applyingLocal = false

    private val localIllusts = ArrayList<Any>()
    private val localNovels = ArrayList<Any>()
    private var illustModelType: Class<*>? = null
    private var novelModelType: Class<*>? = null

    fun start(initialLocal: Boolean) {
        local = initialLocal
        scanExistingViews(container)
        if (initialLocal) ensureLocal()
    }

    fun setLocal(selected: Boolean) {
        Log.i(TAG, "History: backend -> ${if (selected) "local" else "server"}")
        local = selected
        if (selected) {
            scanExistingViews(container)
            if (localReady) applyLocal() else ensureLocal()
        } else {
            restoreOfficial()
        }
    }

    /** Re-reads MMKV, e.g. after a GitHub sync downloaded new rows. */
    fun reloadLocal() {
        if (loading) return
        localReady = false
        loading = false
        localIllusts.clear()
        localNovels.clear()
        Log.i(TAG, "History: reloading local models after cloud sync")
        if (local) ensureLocal()
    }

    fun canDeleteLocal(activity: Activity, work: Any): Boolean {
        if (!local || activity !== this.activity) return false
        val id = modelId(work) ?: return false
        val novel = isNovelWork(work)
        val models = if (novel) localNovels else localIllusts
        return models.any { modelId(it) == id }
    }

    fun deleteLocalWork(work: Any): Boolean {
        if (!local) return false
        val id = modelId(work) ?: return false
        val novel = isNovelWork(work)
        if (!HistoryMmkv.remove(activity.applicationContext, moduleApk, id, novel)) return false
        val models = if (novel) localNovels else localIllusts
        models.removeAll { modelId(it) == id }
        Log.i(TAG, "History: removed local record $id (novel=$novel)")
        activity.runOnUiThread {
            if (!activity.isFinishing && !activity.isDestroyed) applyLocal()
        }
        return true
    }

    private fun modelId(model: Any): Long? {
        val byMethod = runCatching {
            (model.javaClass.getMethod("getId").invoke(model) as? Number)?.toLong()
        }.getOrNull()
        if (byMethod != null) return byMethod
        return runCatching {
            model.javaClass.declaredFields
                .firstOrNull { it.type == java.lang.Long.TYPE }
                ?.apply { isAccessible = true }
                ?.getLong(model)
        }.getOrNull()
    }

    private fun isNovelWork(work: Any): Boolean {
        novelModelType?.let { if (it.isInstance(work)) return true }
        illustModelType?.let { if (it.isInstance(work)) return false }
        return work.toString().startsWith("PixivNovel(")
    }

    fun onAdapterSet(view: View?, adapter: Any?): Any? {
        if (view == null || adapter == null) return null
        val history = isHistoryView(view) || isHistoryAdapter(adapter)
        if (!history) return null

        historyViews.add(view)
        officialAdapters[view] = adapter
        ensureAppendHooks(adapter.javaClass)
        Log.i(TAG, "History: adapter ${adapter.javaClass.name} views=${historyViews.size}")

        if (local && localReady) {
            applyLocalTo(view, adapter)
        } else if (!local && localApplied.contains(adapter)) {
            restoreAdapter(adapter)
        }
        return null
    }

    /** Called from the hooked host insert methods. */
    fun shouldBlockAppend(adapter: Any?): Boolean {
        if (adapter == null || applyingLocal || !local || !localReady) return false
        return officialAdapters.containsValue(adapter)
    }

    private fun ensureLocal() {
        if (loading || localReady) return
        loading = true
        Thread {
            val entries = runCatching {
                HistoryMmkv.load(activity, moduleApk).take(MAX_LOCAL_ENTRIES)
            }.getOrDefault(emptyList())
            val models = buildNativeModels(activity, classLoader, bridge, entries)
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                localIllusts.clear()
                localNovels.clear()
                if (models != null) {
                    localIllusts.addAll(models.illusts)
                    localNovels.addAll(models.novels)
                    illustModelType = models.illustType
                    novelModelType = models.novelType
                }
                localReady = true
                loading = false
                Log.i(
                    TAG,
                    "History: local models ready illust=${localIllusts.size} " +
                        "novel=${localNovels.size}"
                )
                if (local) applyLocal()
            }
        }.start()
    }

    private fun applyLocal() {
        scanExistingViews(container)
        Log.i(TAG, "History: apply local adapters views=${historyViews.size}")
        for (view in historyViews) {
            val adapter = officialAdapters[view] ?: continue
            applyLocalTo(view, adapter)
        }
    }

    private fun applyLocalTo(view: View, adapter: Any) {
        val novel = isNovelAdapter(adapter)
        if (!localApplied.contains(adapter)) {
            snapshots[adapter] = takeSnapshot(adapter, novel)
        }
        clearDataLists(adapter)
        val models = if (novel) localNovels else localIllusts
        if (models.isNotEmpty()) {
            applyingLocal = true
            try {
                invokeInsert(adapter, models, novel)
            } catch (e: Throwable) {
                Log.e(TAG, "History: local insert failed", e)
            } finally {
                applyingLocal = false
            }
        }
        notifyChanged(adapter)
        localApplied.add(adapter)
        val count = itemCount(adapter)
        view.post { updateEmptyOverlay(view, count) }
        Log.i(TAG, "History: local ${if (novel) "novel" else "illust"} rows=$count")
    }

    private fun restoreOfficial() {
        Log.i(TAG, "History: restore server adapters views=${historyViews.size}")
        for (view in historyViews) {
            val adapter = officialAdapters[view] ?: continue
            restoreAdapter(adapter)
            val count = itemCount(adapter)
            view.post { updateEmptyOverlay(view, count) }
        }
    }

    private fun restoreAdapter(adapter: Any) {
        if (!localApplied.remove(adapter)) return
        val snapshot = snapshots.remove(adapter) ?: return
        clearDataLists(adapter)
        for ((field, values) in snapshot.lists) {
            (readList(field, adapter) as? MutableList<Any>)?.addAll(values)
        }
        notifyChanged(adapter)
        Log.i(TAG, "History: server rows restored=${itemCount(adapter)}")
    }

    private fun scanExistingViews(view: View) {
        if (isRecyclerView(view)) {
            val adapter = runCatching {
                view.javaClass.getMethod("getAdapter").invoke(view)
            }.getOrNull()
            onAdapterSet(view, adapter)
            return
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                scanExistingViews(view.getChildAt(i))
            }
        }
    }

    private fun isRecyclerView(view: View): Boolean {
        var cls: Class<*>? = view.javaClass
        while (cls != null) {
            if (cls.name == "androidx.recyclerview.widget.RecyclerView") return true
            cls = cls.superclass
        }
        return false
    }

    private fun isHistoryView(view: View): Boolean {
        var parent = view.parent
        while (parent != null) {
            if (parent === container) return true
            parent = parent.parent
        }
        return false
    }

    private fun ensureAppendHooks(cls: Class<*>) {
        val hooker = HistoryBackendRegistry.hookMethod ?: return
        val hooked = HistoryBackendRegistry.hookedAdapterClasses
        synchronized(hooked) {
            if (!hooked.add(cls.name)) return
        }
        for (method in collectionInsertMethods(cls)) {
            runCatching { hooker(method) }
                .onFailure { Log.w(TAG, "History: adapter append hook failed: ${it.message}") }
        }
    }

    /** The adapter's screen-type enum, e.g. BROWSING_HISTORY_ILLUST_MANGA. */
    private fun historyScreenEnum(adapter: Any): Enum<*>? {
        var fallback: Enum<*>? = null
        var cls: Class<*>? = adapter.javaClass
        while (cls != null && cls != Any::class.java) {
            for (field in cls.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                field.isAccessible = true
                val value = runCatching { field.get(adapter) }.getOrNull() as? Enum<*> ?: continue
                if (value.name.contains("COLLECTION")) return null
                if (value.name.contains("BROWSING_HISTORY")) {
                    // Prefer the screen enum (ILLUST_MANGA / NOVEL) over other
                    // BROWSING_HISTORY_* enum fields.
                    if (value.name.contains("ILLUST") || value.name.contains("NOVEL")) {
                        return value
                    }
                    if (fallback == null) fallback = value
                }
            }
            cls = cls.superclass
        }
        return fallback
    }

    private fun isNovelAdapter(adapter: Any): Boolean {
        return historyScreenEnum(adapter)?.name?.contains("NOVEL") == true
    }

    private fun invokeInsert(adapter: Any, models: List<Any>, novel: Boolean) {
        // Method names are obfuscated per release, so discover every method
        // that accepts a collection and pick by declaration order (illust
        // insert is declared before novel insert in Pixiv's history adapter).
        val candidates = collectionInsertMethods(adapter.javaClass)
        if (candidates.isEmpty()) {
            Log.w(
                TAG,
                "History: no insert candidates in ${adapter.javaClass.name}: " +
                    adapter.javaClass.declaredMethods.joinToString {
                        "${it.name}(${it.parameterTypes.joinToString { p -> p.name }})"
                    }
            )
            error("History insert method not found")
        }
        val targetType = if (novel) novelModelType else illustModelType
        val byModel = targetType?.let { type ->
            candidates.firstOrNull { genericArgument(it) == type }
        }
        val method = byModel ?: when {
            // 6.208.0/6.206.0 use f()/i(); older builds used a()/e().
            novel -> candidates.firstOrNull { it.name == "i" }
                ?: candidates.firstOrNull { it.name == "e" }
                ?: candidates.getOrNull(1)
                ?: candidates[0]
            else -> candidates.firstOrNull { it.name == "f" }
                ?: candidates.firstOrNull { it.name == "a" }
                ?: candidates[0]
        }
        Log.i(
            TAG,
            "History: insert ${if (novel) "novel" else "illust"} via ${method.name} " +
                "(${if (byModel != null) "generic" else "heuristic"}) " +
                "candidates=${candidates.joinToString { it.name }}"
        )
        method.isAccessible = true
        method.invoke(adapter, models)
    }

    private fun genericArgument(method: Method): Class<*>? {
        val parameter = method.genericParameterTypes.firstOrNull() as? ParameterizedType
            ?: return null
        return parameter.actualTypeArguments.firstOrNull() as? Class<*>
    }

    private fun takeSnapshot(adapter: Any, novel: Boolean): AdapterSnapshot {
        val lists = dataListFields(adapter.javaClass).map { field ->
            field to ArrayList(readList(field, adapter) ?: emptyList<Any>())
        }
        return AdapterSnapshot(novel, lists)
    }

    private fun clearDataLists(adapter: Any) {
        for (field in dataListFields(adapter.javaClass)) {
            (readList(field, adapter) as? MutableList<Any>)?.clear()
        }
    }

    private fun readList(field: Field, adapter: Any): List<Any>? {
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        return runCatching { field.get(adapter) as? List<Any> }.getOrNull()
    }

    private fun dataListFields(cls: Class<*>): List<Field> {
        val fields = ArrayList<Field>()
        var current: Class<*>? = cls
        while (current != null && current != Any::class.java) {
            for (field in current.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                if (!List::class.java.isAssignableFrom(field.type)) continue
                field.isAccessible = true
                fields.add(field)
            }
            current = current.superclass
        }
        return fields
    }
}

private const val TAG = "PAuxiliary"
private const val MAX_LOCAL_ENTRIES = 120
private const val INFO_OVERLAY =
    "jp.pxv.android.feature.component.androidview.overlay.InfoOverlayView"

private class AdapterSnapshot(
    val novel: Boolean,
    val lists: List<Pair<Field, List<Any>>>
)

private data class NativeHistoryModels(
    val illusts: List<Any>,
    val novels: List<Any>,
    val illustType: Class<*>?,
    val novelType: Class<*>?
)

/** Methods that append a page of items: void foo(Collection/List). */
private fun declaredCollectionInsertMethods(cls: Class<*>): List<Method> {
    val result = ArrayList<Method>()
    for (method in cls.declaredMethods) {
        if (method.parameterCount != 1) continue
        if (method.returnType != Void.TYPE) continue
        if (Modifier.isStatic(method.modifiers)) continue
        if (method.isBridge || method.isSynthetic) continue
        val type = method.parameterTypes[0]
        if (type == Any::class.java) continue
        if (!type.isAssignableFrom(ArrayList::class.java)) continue
        result.add(method)
    }
    return result
}

private fun collectionInsertMethods(cls: Class<*>): List<Method> {
    val result = ArrayList<Method>()
    var current: Class<*>? = cls
    while (current != null && current != Any::class.java) {
        result.addAll(declaredCollectionInsertMethods(current))
        current = current.superclass
    }
    return result
}

private fun isHistoryAdapter(adapter: Any): Boolean {
    if (collectionInsertMethods(adapter.javaClass).size < 2) return false
    // kb4 is shared by history, collection and detail-pager screens, so the
    // screen enum must say BROWSING_HISTORY rather than COLLECTION_*/ILLUST_*.
    return hasBrowsingHistoryEnum(adapter)
}

private fun hasBrowsingHistoryEnum(adapter: Any): Boolean {
    var current: Class<*>? = adapter.javaClass
    while (current != null && current != Any::class.java) {
        for (field in current.declaredFields) {
            if (Modifier.isStatic(field.modifiers)) continue
            field.isAccessible = true
            val value = runCatching { field.get(adapter) }.getOrNull() as? Enum<*> ?: continue
            if (value.name.contains("BROWSING_HISTORY")) return true
            if (value.name.contains("COLLECTION")) return false
        }
        current = current.superclass
    }
    return false
}

private fun findMapperClass(
    bridge: DexKitBridge?,
    classLoader: ClassLoader,
    dtoName: String,
    fallback: String
): Class<*>? {
    val dtoClass = runCatching { Class.forName(dtoName, false, classLoader) }.getOrNull()
    if (bridge != null && bridge.isValid && dtoClass != null) {
        runCatching {
            val methods = bridge.findMethod {
                matcher { paramTypes = listOf(dtoName) }
            }
            for (method in methods) {
                if (method.returnTypeName == "void" || method.returnTypeName == "V") continue
                val cls = method.getClassInstance(classLoader) ?: continue
                if (cls.declaredMethods.any {
                        it.name == "a" && it.parameterCount == 1 &&
                            it.parameterTypes[0] == dtoClass
                    }
                ) {
                    Log.i(TAG, "History: mapper=${cls.name} via DexKit ($dtoName)")
                    return cls
                }
            }
        }.onFailure { Log.w(TAG, "History: DexKit mapper $dtoName failed: ${it.message}") }
    }
    return runCatching {
        Class.forName(fallback, false, classLoader).also {
            Log.i(TAG, "History: mapper ${it.name} via fallback")
        }
    }.getOrNull()
}

/**
 * Pixiv's Hilt graph holds its own Gson. Its field names change between
 * releases, so fall back to a configured Gson when the graph lookup is not
 * reliable.
 */
private fun createGson(graph: Any?, classLoader: ClassLoader): Any? {
    if (graph != null) {
        directGson(graph, classLoader)?.let { return it }
    }
    return runCatching {
        // FieldNamingPolicy is obfuscated in some Pixiv builds, and the DTOs
        // already carry @SerializedName annotations, so only the date format
        // needs configuring here.
        val builderClass = Class.forName("com.google.gson.GsonBuilder", false, classLoader)
        val builder = builderClass.getConstructor().newInstance()
        builderClass.getMethod("setDateFormat", String::class.java)
            .invoke(builder, "yyyy-MM-dd'T'HH:mm:ss")
        builderClass.getMethod("create").invoke(builder)
    }.onFailure { Log.w(TAG, "History: Gson fallback failed: ${it.message}") }
        .getOrNull()
}

private fun directGson(graph: Any, classLoader: ClassLoader): Any? {
    val gsonClass = runCatching {
        Class.forName("com.google.gson.Gson", false, classLoader)
    }.getOrNull() ?: return null
    var cls: Class<*>? = graph.javaClass
    while (cls != null) {
        for (field in cls.declaredFields) {
            if (Modifier.isStatic(field.modifiers)) continue
            field.isAccessible = true
            val value = runCatching { field.get(graph) }.getOrNull() ?: continue
            if (gsonClass.isInstance(value)) return value
        }
        cls = cls.superclass
    }
    return null
}

private fun instantiate(cls: Class<*>): Any? = instantiate(cls, 0)

private fun instantiate(cls: Class<*>, depth: Int): Any? {
    if (depth > 4) return null
    runCatching {
        val ctor = cls.getDeclaredConstructor().apply { isAccessible = true }
        return ctor.newInstance()
    }
    runCatching {
        val ctor = cls.getDeclaredConstructor(java.lang.Byte.TYPE).apply { isAccessible = true }
        return ctor.newInstance(0.toByte())
    }
    val ctor = cls.declaredConstructors.firstOrNull { candidate ->
        candidate.parameterCount in 1..4 &&
            candidate.parameterTypes.all {
                it.isPrimitive || it == String::class.java ||
                    (!it.isInterface && !Modifier.isAbstract(it.modifiers))
            }
    } ?: return null
    val args = ctor.parameterTypes.map { type ->
        when {
            type == java.lang.Byte.TYPE -> 0.toByte()
            type == java.lang.Integer.TYPE -> 0
            type == java.lang.Boolean.TYPE -> false
            type == String::class.java -> ""
            else -> instantiate(type, depth + 1)
        }
    }
    if (args.any { it == null }) return null
    ctor.isAccessible = true
    return ctor.newInstance(*args.toTypedArray())
}

private fun buildNativeModels(
    activity: Activity,
    classLoader: ClassLoader,
    bridge: DexKitBridge?,
    entries: List<LocalHistoryEntry>
): NativeHistoryModels? {
    if (entries.isEmpty()) {
        return NativeHistoryModels(emptyList(), emptyList(), null, null)
    }

    return runCatching {
        val graph = runCatching { hiltGraph(activity) }.getOrNull()
        val gson = createGson(graph, classLoader) ?: error("Gson unavailable")
        val illustDtoName = "jp.pxv.android.data.common.remote.dto.PixivIllustApiModel"
        val novelDtoName = "jp.pxv.android.data.common.remote.dto.PixivNovelApiModel"
        val illustDtoClass = Class.forName(illustDtoName, false, classLoader)
        val novelDtoClass = Class.forName(novelDtoName, false, classLoader)
        val illustMapper = resolveMapper(
            graph,
            findMapperClass(bridge, classLoader, illustDtoName, "gk7"),
            "Q2"
        ) ?: error("Illust mapper unavailable")
        val novelMapper = resolveMapper(
            graph,
            findMapperClass(bridge, classLoader, novelDtoName, "km7"),
            "S2"
        ) ?: error("Novel mapper unavailable")
        val fromJson = gson.javaClass.getMethod(
            "fromJson",
            String::class.java,
            Class::class.java
        )
        val illustMethod = illustMapper.javaClass.getMethod("a", illustDtoClass)
        val novelMethod = novelMapper.javaClass.getMethod("a", novelDtoClass)

        val executor = Executors.newFixedThreadPool(8)
        val futures = entries.map { entry ->
            executor.submit(Callable<Pair<Boolean, Any>?> {
                val json = PidSearchClient.historyDetailRaw(
                    activity,
                    entry.contentType,
                    entry.workId
                ) ?: run {
                    Log.w(TAG, "History: detail empty ${entry.contentType}:${entry.workId}")
                    return@Callable null
                }
                val novel = entry.contentType == "novel"
                val dtoClass = if (novel) novelDtoClass else illustDtoClass
                val dto = fromJson.invoke(gson, json.toString(), dtoClass)
                    ?: return@Callable null
                val mapper = if (novel) novelMapper else illustMapper
                val method = if (novel) novelMethod else illustMethod
                val model = synchronized(mapper) { method.invoke(mapper, dto) }
                    ?: return@Callable null
                novel to model
            })
        }
        val results = futures.mapNotNull { future ->
            runCatching { future.get(20, TimeUnit.SECONDS) }
                .onFailure {
                    Log.w(
                        TAG,
                        "History: local entry mapping failed: " +
                            (it.cause?.message ?: it.message)
                    )
                }
                .getOrNull()
        }
        executor.shutdownNow()

        NativeHistoryModels(
            illusts = results.filter { !it.first }.map { it.second },
            novels = results.filter { it.first }.map { it.second },
            illustType = illustMethod.returnType,
            novelType = novelMethod.returnType
        ).also {
            Log.i(
                TAG,
                "History: native models illusts=${it.illusts.size} novels=${it.novels.size}"
            )
        }
    }.onFailure { Log.e(TAG, "History: native model build failed", it) }
        .getOrNull()
}

/**
 * Resolve a mapper from the Hilt graph. The preferred field name is only a
 * fast path; if obfuscation renames it, scan providers for one that returns
 * the mapper class instead of constructing a fake instance.
 */
private fun resolveMapper(
    graph: Any?,
    mapperClass: Class<*>?,
    preferredField: String
): Any? {
    if (mapperClass == null) return null
    if (graph != null) {
        runCatching { providerValue(graph, preferredField) }
            .getOrNull()
            ?.takeIf { mapperClass.isInstance(it) }
            ?.let {
                Log.i(TAG, "History: mapper ${mapperClass.name} via graph.$preferredField")
                return it
            }
        findProviderValue(graph, mapperClass)?.let {
            Log.i(TAG, "History: mapper ${mapperClass.name} via graph scan")
            return it
        }
    }
    return instantiate(mapperClass)
}

private fun findProviderValue(graph: Any, target: Class<*>): Any? {
    var cls: Class<*>? = graph.javaClass
    while (cls != null && cls != Any::class.java) {
        for (field in cls.declaredFields) {
            if (Modifier.isStatic(field.modifiers)) continue
            field.isAccessible = true
            val value = runCatching { field.get(graph) }.getOrNull() ?: continue
            if (target.isInstance(value)) return value
            val getter = runCatching { value.javaClass.getMethod("get") }.getOrNull()
                ?: continue
            val result = runCatching { getter.invoke(value) }.getOrNull() ?: continue
            if (target.isInstance(result)) return result
        }
        cls = cls.superclass
    }
    return null
}

private fun hiltGraph(activity: Activity): Any? {
    val component = activity.javaClass.getMethod("e").invoke(activity)
        ?: return null
    val field = component.javaClass.getDeclaredField("a").apply { isAccessible = true }
    return field.get(component)
}

private fun providerValue(graph: Any, fieldName: String): Any? {
    val field = graph.javaClass.getDeclaredField(fieldName).apply { isAccessible = true }
    val provider = field.get(graph) ?: return null
    val getter: Method = provider.javaClass.getMethod("get").apply { isAccessible = true }
    return getter.invoke(provider)
}

private fun notifyChanged(adapter: Any) {
    runCatching {
        adapter.javaClass.getMethod("notifyDataSetChanged").invoke(adapter)
    }.onFailure { Log.w(TAG, "History: notifyDataSetChanged failed: ${it.message}") }
}

private fun itemCount(adapter: Any?): Int {
    if (adapter == null) return 0
    return runCatching {
        adapter.javaClass.getMethod("getItemCount").invoke(adapter) as? Int ?: 0
    }.getOrDefault(0)
}

private fun updateEmptyOverlay(view: View, count: Int) {
    val visibility = if (count > 0) View.GONE else View.VISIBLE
    var parent = view.parent
    while (parent is ViewGroup) {
        val overlays = findViewsByClass(parent, INFO_OVERLAY)
        if (overlays.isNotEmpty()) {
            overlays.forEach { it.visibility = visibility }
            return
        }
        parent = parent.parent
    }
}

private fun findViewsByClass(view: View, className: String): List<View> {
    val result = ArrayList<View>()
    fun walk(current: View) {
        if (current.javaClass.name == className) result.add(current)
        if (current is ViewGroup) {
            for (i in 0 until current.childCount) walk(current.getChildAt(i))
        }
    }
    walk(view)
    return result
}

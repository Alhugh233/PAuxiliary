package com.pixiv.pauxv

import android.app.Activity
import android.content.Context
import android.util.Log
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ProgressBar
import android.widget.TextView
import java.lang.reflect.Method
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import org.luckypray.dexkit.DexKitBridge

/**
 * Native browsing-history page.
 *
 * Pixiv's own i74 adapter only accepts its internal ce7/hg7 models. We keep
 * the exact native item views and adapter, fetch the metadata for local IDs,
 * and let Pixiv's own DTO -> domain mappers build those models.
 */
internal class NativeHistoryPage(
    private val activity: Activity,
    private val classLoader: ClassLoader,
    private val bridge: DexKitBridge?,
    private val moduleApk: String,
    private val emptyText: String
) {
    val view: View
    private val recycler: View?
    private val progress = ProgressBar(activity).apply { isIndeterminate = true }
    private val empty = TextView(activity).apply {
        text = emptyText
        gravity = Gravity.CENTER
        visibility = View.GONE
    }
    private val adapter: Any?
    private var started = false

    init {
        val root = FrameLayout(activity)
        recycler = createRecyclerView(activity, classLoader)
        if (recycler != null) {
            root.addView(
                recycler,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
        }
        root.addView(
            progress,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
        root.addView(
            empty,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER
            )
        )
        adapter = createNativeAdapter(activity, classLoader, bridge)
        val currentRecycler = recycler
        val currentAdapter = adapter
        if (currentRecycler != null && currentAdapter != null) {
            setAdapter(currentRecycler, classLoader, currentAdapter)
        }
        view = root
    }

    fun load() {
        if (started) return
        started = true
        Thread {
            val entries = runCatching {
                HistoryMmkv.load(activity, moduleApk).take(120)
            }.getOrDefault(emptyList())
            val models = buildNativeModels(activity, classLoader, bridge, entries)
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                val currentAdapter = adapter
                if (currentAdapter != null && models != null) {
                    runCatching {
                        addIllusts(currentAdapter, models.illusts)
                    }.onFailure { Log.e(TAG, "History: native illust feed failed", it) }
                    runCatching {
                        setNovelFeedContext(currentAdapter, classLoader, bridge)
                        addNovels(currentAdapter, models.novels)
                    }.onFailure { Log.e(TAG, "History: native novel feed failed", it) }
                }
                progress.visibility = View.GONE
                if (
                    currentAdapter == null ||
                    models == null ||
                    (models.illusts.isEmpty() && models.novels.isEmpty())
                ) {
                    empty.visibility = View.VISIBLE
                }
            }
        }.start()
    }
}


private const val TAG = "PAuxiliary"

private data class NativeHistoryModels(
    val illusts: List<Any>,
    val novels: List<Any>
)

private fun findHistoryAdapterClass(
    bridge: DexKitBridge?,
    classLoader: ClassLoader
): Class<*>? {
    if (bridge != null && bridge.isValid) {
        runCatching {
            val classes = bridge.findClass {
                matcher { addUsingString("addItem") }
            }
            for (classData in classes) {
                val cls = classData.getInstance(classLoader)
                if (isHistoryAdapter(cls)) {
                    Log.i(TAG, "History: adapter=${cls.name} via DexKit")
                    return cls
                }
            }
        }.onFailure { Log.w(TAG, "History: DexKit adapter search failed: ${it.message}") }
    }
    return runCatching {
        Class.forName("defpackage.i74", false, classLoader).also {
            Log.i(TAG, "History: adapter=${it.name} via fallback")
        }
    }.getOrNull()
}

private fun isHistoryAdapter(cls: Class<*>): Boolean {
    val hasIllust = cls.declaredMethods.any {
        it.name == "a" && it.parameterCount == 1 &&
            List::class.java.isAssignableFrom(it.parameterTypes[0])
    }
    val hasNovel = cls.declaredMethods.any {
        it.name == "e" && it.parameterCount == 1 &&
            List::class.java.isAssignableFrom(it.parameterTypes[0])
    }
    return hasIllust && hasNovel
}

private fun findEnumClass(
    bridge: DexKitBridge?,
    classLoader: ClassLoader,
    marker: String,
    requiredConstant: String,
    fallback: String
): Class<*>? {
    if (bridge != null && bridge.isValid) {
        runCatching {
            val classes = bridge.findClass {
                matcher { addUsingString(marker) }
            }
            for (classData in classes) {
                val cls = classData.getInstance(classLoader)
                if (cls.isEnum && cls.enumConstants?.any {
                        (it as? Enum<*>)?.name == requiredConstant
                    } == true
                ) {
                    Log.i(TAG, "History: enum ${cls.name} via DexKit ($marker)")
                    return cls
                }
            }
        }.onFailure { Log.w(TAG, "History: DexKit enum $marker failed: ${it.message}") }
    }
    return runCatching {
        Class.forName(fallback, false, classLoader).also {
            Log.i(TAG, "History: enum ${it.name} via fallback")
        }
    }.getOrNull()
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

private fun createGson(graph: Any?, classLoader: ClassLoader): Any? {
    if (graph != null) {
        firstProviderValue(graph, "H", "i2", "O0")?.let { return it }
    }
    return runCatching {
        val builderClass = Class.forName("com.google.gson.GsonBuilder", false, classLoader)
        val builder = builderClass.getConstructor().newInstance()
        builderClass
            .getMethod("setDateFormat", String::class.java)
            .invoke(builder, "yyyy-MM-dd'T'HH:mm:ss")
        builderClass.getMethod("create").invoke(builder)
    }.getOrNull()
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
                    (!it.isInterface && !java.lang.reflect.Modifier.isAbstract(it.modifiers))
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

private fun createRecyclerView(activity: Activity, classLoader: ClassLoader): View? {
    return runCatching {
        val recyclerClass = Class.forName(
            "androidx.recyclerview.widget.RecyclerView",
            false,
            classLoader
        )
        val recycler = recyclerClass
            .getConstructor(Context::class.java)
            .newInstance(activity) as View
        val layoutManagerClass = Class.forName(
            "androidx.recyclerview.widget.LinearLayoutManager",
            false,
            classLoader
        )
        val layoutManager = layoutManagerClass
            .getConstructor(Context::class.java)
            .newInstance(activity)
        val recyclerLayoutManagerClass = Class.forName(
            "androidx.recyclerview.widget.RecyclerView\$LayoutManager",
            false,
            classLoader
        )
        recyclerClass
            .getMethod("setLayoutManager", recyclerLayoutManagerClass)
            .invoke(recycler, layoutManager)
        recycler
    }.onFailure { Log.e(TAG, "History: native RecyclerView unavailable", it) }
        .getOrNull()
}

private fun createNativeAdapter(
    activity: Activity,
    classLoader: ClassLoader,
    bridge: DexKitBridge?
): Any? {
    return runCatching {
        val adapterClass = findHistoryAdapterClass(bridge, classLoader)
            ?: error("History adapter not found")
        val screenClass = Class.forName(
            "jp.pxv.android.domain.commonentity.BrowsingHistoryScreen",
            false,
            classLoader
        )
        val lifecycle = activity.javaClass
            .getMethod("getLifecycle")
            .invoke(activity)
        val kgClass = findEnumClass(
            bridge,
            classLoader,
            "BrowsingHistoryIllustManga",
            "BROWSING_HISTORY_ILLUST_MANGA",
            "defpackage.kg"
        ) ?: error("kg enum not found")
        val kg = enumValue(kgClass, "BROWSING_HISTORY_ILLUST_MANGA")
        val constructor = adapterClass.constructors.firstOrNull {
            it.parameterCount == 4 &&
                it.parameterTypes[2].isEnum &&
                it.parameterTypes[3].name == screenClass.name
        } ?: error("History adapter constructor not found")
        constructor.isAccessible = true
        constructor.newInstance(activity, lifecycle, kg, null)
    }.onFailure { Log.e(TAG, "History: native i74 adapter unavailable", it) }
        .getOrNull()
}

private fun setAdapter(recyclerView: View, classLoader: ClassLoader, adapter: Any) {
    val adapterClass = Class.forName(
        "androidx.recyclerview.widget.RecyclerView\$Adapter",
        false,
        classLoader
    )
    recyclerView.javaClass
        .getMethod("setAdapter", adapterClass)
        .invoke(recyclerView, adapter)
}

private fun enumValue(enumClass: Class<*>, name: String): Any {
    return enumClass.enumConstants
        ?.firstOrNull { (it as? Enum<*>)?.name == name }
        ?: error("Missing enum $name in ${enumClass.name}")
}

private fun buildNativeModels(
    activity: Activity,
    classLoader: ClassLoader,
    bridge: DexKitBridge?,
    entries: List<LocalHistoryEntry>
): NativeHistoryModels? {
    if (entries.isEmpty()) return NativeHistoryModels(emptyList(), emptyList())

    return runCatching {
        val graph = runCatching { hiltGraph(activity) }.getOrNull()
        val gson = createGson(graph, classLoader) ?: error("Gson unavailable")
        val illustDtoName = "jp.pxv.android.data.common.remote.dto.PixivIllustApiModel"
        val novelDtoName = "jp.pxv.android.data.common.remote.dto.PixivNovelApiModel"
        val illustDtoClass = Class.forName(illustDtoName, false, classLoader)
        val novelDtoClass = Class.forName(novelDtoName, false, classLoader)
        val illustMapper = findMapperClass(
            bridge,
            classLoader,
            illustDtoName,
            "defpackage.he7"
        )?.let { instantiate(it) ?: graph?.let { g -> providerValue(g, "Q2") } }
            ?: error("Illust mapper unavailable")
        val novelMapper = findMapperClass(
            bridge,
            classLoader,
            novelDtoName,
            "defpackage.lg7"
        )?.let { instantiate(it) ?: graph?.let { g -> providerValue(g, "S2") } }
            ?: error("Novel mapper unavailable")
        val fromJson = gson.javaClass.getMethod(
            "fromJson",
            String::class.java,
            Class::class.java
        )
        val illustMethod = illustMapper.javaClass.getMethod("a", illustDtoClass)
        val novelMethod = novelMapper.javaClass.getMethod("a", novelDtoClass)

        val executor = Executors.newFixedThreadPool(4)
        val futures = entries.map { entry ->
            executor.submit(Callable<Pair<Boolean, Any>?> {
                val json = PidSearchClient.historyDetailRaw(
                    activity,
                    entry.contentType,
                    entry.workId
                ) ?: return@Callable null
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
        val results = futures.mapNotNull {
            runCatching { it.get(30, TimeUnit.SECONDS) }.getOrNull()
        }
        executor.shutdownNow()

        NativeHistoryModels(
            illusts = results.filter { !it.first }.map { it.second },
            novels = results.filter { it.first }.map { it.second }
        ).also {
            Log.i(
                TAG,
                "History: native models illusts=${it.illusts.size} novels=${it.novels.size}"
            )
        }
    }.onFailure { Log.e(TAG, "History: native model build failed", it) }
        .getOrNull()
}

private fun hiltGraph(activity: Activity): Any? {
    val component = activity.javaClass.getMethod("e").invoke(activity)
        ?: return null
    val field = component.javaClass.getDeclaredField("a").apply { isAccessible = true }
    return field.get(component)
}

private fun firstProviderValue(graph: Any, vararg fieldNames: String): Any? {
    for (name in fieldNames) {
        val value = runCatching { providerValue(graph, name) }.getOrNull()
        if (value != null) return value
    }
    return null
}

private fun providerValue(graph: Any, fieldName: String): Any? {
    val field = graph.javaClass.getDeclaredField(fieldName).apply { isAccessible = true }
    val provider = field.get(graph) ?: return null
    val getter: Method = provider.javaClass.getMethod("get").apply { isAccessible = true }
    return getter.invoke(provider)
}

private fun setNovelFeedContext(
    adapter: Any,
    classLoader: ClassLoader,
    bridge: DexKitBridge?
) {
    val ufClass = findEnumClass(
        bridge,
        classLoader,
        "browsing_history",
        "BROWSING_HISTORY",
        "defpackage.uf"
    ) ?: error("uf enum not found")
    val uf = enumValue(ufClass, "BROWSING_HISTORY")
    val field = adapter.javaClass.getDeclaredField("v").apply { isAccessible = true }
    field.set(adapter, uf)
}

private fun addIllusts(adapter: Any, models: List<Any>) {
    if (models.isEmpty()) return
    adapter.javaClass.getMethod("a", List::class.java).invoke(adapter, models)
}

private fun addNovels(adapter: Any, models: List<Any>) {
    if (models.isEmpty()) return
    adapter.javaClass.getMethod("e", List::class.java).invoke(adapter, models)
}

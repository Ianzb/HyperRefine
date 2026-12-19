/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 126828eb62ae2d790998d7edfafb99d06b9943c6.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: tile capture is gated by the enabled flag and the quick-tile gesture config with
 * identity-deduplicated weak references; fixed toggle actions and qs_tile gestures both invoke the official live tile
 * click path; tile picking uses a package-restricted broadcast only for listing live tiles; matching is exact-first
 * and refuses ambiguous queries; official fixed-action clicks require a non-destroyed RESUMED-listening tile so its
 * cached state is fresh and otherwise fall back to direct system APIs; click invocation success is distinct from
 * settled state, which the executor verifies by observing the live tile's state before showing outcome feedback.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.app.BroadcastOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.util.Locale

/** 控制中心快捷磁贴的活体捕获、列表回复与手势触发。 */
object CapsuleTileBridge {

    private const val TAG = "CapsuleBar"

    private val capture = CapsuleTileCapture(::readTileSpec)
    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }
    private val invoker by lazy {
        CapsuleTileInvoker(
            isMainThread = { Looper.myLooper() == Looper.getMainLooper() },
            postToMain = { task -> mainHandler.post(task) },
            onError = { label, t -> HookHelper.log("$TAG $label", t) },
        )
    }

    /** 是否已为当前 SystemUI 进程安装过捕获 Hook。 */
    @Volatile
    private var hooksInstalled = false

    private var tileReceiver: BroadcastReceiver? = null
    private var receiverContext: WeakReference<Context>? = null

    data class TileEntry(val spec: String, val label: String, val className: String)

    sealed class TileMatchResult {
        data class Matched(val entry: TileEntry) : TileMatchResult()
        data class Ambiguous(val candidates: List<TileEntry>) : TileMatchResult()
        data object NotFound : TileMatchResult()
        data object EmptyQuery : TileMatchResult()
    }

    private val TILE_CLASSES = listOf(
        "com.android.systemui.qs.tileimpl.QSTileImpl",
        "com.android.systemui.qs.tileimpl.MiuiQSTileImpl",
    )

    private val HOST_CLASSES = listOf(
        "com.android.systemui.qs.QSTileHost",
        "com.android.systemui.qs.QSHostAdapter",
        "com.android.systemui.qs.MiuiQSTileHost",
        "com.android.systemui.qs.pipeline.domain.adapter.MiuiQSHostAdapter",
        "com.android.systemui.qs.pipeline.domain.interactor.CurrentTilesInteractorImpl",
    )

    private val TILE_METHODS = arrayOf("setTileSpec", "refreshState", "getState")
    private val HOST_METHODS = arrayOf(
        "getTiles", "onTuningChanged", "recreateTiles", "getCurrentTiles", "getCurrentQSTiles", "setTiles", "addTile"
    )

    private fun isEnabledForRecording(): Boolean = CapsuleBarRuntime.isEnabledFast()

    private fun isNeededForTileRecording(): Boolean = CapsuleBarRuntime.isTileBridgeNeededFast()

    private fun isNeededForTilePicker(): Boolean = CapsuleBarRuntime.isTilePickerNeededFast()

    fun installHooks(cl: ClassLoader) {
        if (hooksInstalled) return
        hooksInstalled = true
        var hits = 0
        for (name in TILE_CLASSES) {
            val cls = Reflect.findClassIfExists(name, cl) ?: continue
            hits++
            hookConstructorsAfter(cls) { recordTile(it.thisObject, refreshSpec = false) }
            for (mName in TILE_METHODS) {
                hookMethodsAfter(cls, mName) {
                    recordTile(it.thisObject, refreshSpec = mName == "setTileSpec")
                }
            }
        }
        for (name in HOST_CLASSES) {
            val cls = Reflect.findClassIfExists(name, cl) ?: continue
            hits++
            hookConstructorsAfter(cls) { recordHost(it.thisObject) }
            for (mName in HOST_METHODS) hookMethodsAfter(cls, mName) { recordHost(it.thisObject) }
        }
        HookHelper.log("$TAG tile bridge installed hits=$hits")
    }

    private fun hookConstructorsAfter(cls: Class<*>, callback: (cn.ianzb.hyperrefine.hook.xposed.HookParam) -> Unit) {
        cls.declaredConstructors.forEach { ctor ->
            runCatching { HookHelper.hookAfter(ctor) { p -> safeCallback { callback(p) } } }
        }
    }

    private fun hookMethodsAfter(cls: Class<*>, methodName: String, callback: (cn.ianzb.hyperrefine.hook.xposed.HookParam) -> Unit) {
        cls.declaredMethods
            .filter { it.name == methodName && !java.lang.reflect.Modifier.isAbstract(it.modifiers) }
            .forEach { method ->
                runCatching { HookHelper.hookAfter(method) { p -> safeCallback { callback(p) } } }
            }
    }

    private inline fun safeCallback(block: () -> Unit) {
        try {
            block()
        } catch (_: Throwable) {
        }
    }

    fun recordHost(host: Any?) {
        if (host == null || !isEnabledForRecording()) return
        capture.recordHost(host, enabled = true)
    }

    /**
     * 记录磁贴。未配置快捷磁贴手势时在入口直接返回（零反射、零弱引用分配）；
     * 已记录过的同一磁贴在高频回调中直接命中身份缓存，仅 `setTileSpec` 会刷新规格。
     */
    fun recordTile(tile: Any?, refreshSpec: Boolean = false) {
        if (tile == null || !isNeededForTileRecording()) return
        capture.recordTile(tile, needed = true, refreshSpec = refreshSpec)
    }

    private fun collectLiveTileMap(): LinkedHashMap<String, Any> {
        val map = LinkedHashMap<String, Any>()
        for (host in capture.hostsSnapshot()) extractTilesFromHost(host, map)

        for ((recordedSpec, tile) in capture.tilesSnapshot()) {
            val currentSpec = readTileSpec(tile)
            val spec = currentSpec.ifEmpty { recordedSpec }
            if (spec.isNotEmpty() && !map.containsKey(spec)) map[spec] = tile
        }
        return map
    }

    private fun extractTilesFromHost(host: Any, out: MutableMap<String, Any>) {
        for (mName in arrayOf("getTiles", "getCurrentTiles", "getCurrentQSTiles")) {
            try {
                val res = host.javaClass.getMethod(mName).invoke(host)
                if (res is Collection<*>) {
                    for (item in res) {
                        val tile = unwrapTileModel(item)
                        val spec = if (tile != null) readTileSpec(tile) else ""
                        if (tile != null && spec.isNotEmpty()) out[spec] = tile
                    }
                }
            } catch (_: Throwable) {
            }
        }
        try {
            var c: Class<*>? = host.javaClass
            while (c != null && c != Any::class.java) {
                for (f: Field in c.declaredFields) {
                    if ((f.name == "mTiles" || f.name == "specsToTiles") &&
                        Map::class.java.isAssignableFrom(f.type)
                    ) {
                        f.isAccessible = true
                        val mapObj = f.get(host)
                        if (mapObj is Map<*, *>) {
                            for (raw in mapObj.values) {
                                if (raw == null) continue
                                val tile = unwrapTileModel(raw) ?: continue
                                val spec = readTileSpec(tile)
                                if (spec.isNotEmpty()) out[spec] = tile
                            }
                        }
                    }
                }
                c = c.superclass
            }
        } catch (_: Throwable) {
        }
    }

    private fun unwrapTileModel(item: Any?): Any? {
        if (item == null) return null
        runCatching {
            item.javaClass.getMethod("getTile").invoke(item)
        }.getOrNull()?.let { return it }
        // 新版 CurrentTilesInteractor 返回 TileOrNotInstalled$Tile 包装对象（只有 tile 字段，无 getter）。
        return runCatching { Reflect.getObjectField(item, "tile") }.getOrNull()
            ?.takeIf { it.javaClass.name != item.javaClass.name }
            ?: item
    }

    private fun readTileSpec(tile: Any?): String {
        if (tile == null) return ""
        try {
            val s = tile.javaClass.getMethod("getTileSpec").invoke(tile)
            if (s != null) return s.toString().trim()
        } catch (_: Throwable) {
        }
        return try {
            Reflect.getObjectField(tile, "mTileSpec")?.toString()?.trim() ?: ""
        } catch (_: Throwable) {
            ""
        }
    }

    private fun readTileLabel(tile: Any?): String {
        if (tile == null) return ""
        try {
            val state = tile.javaClass.getMethod("getState").invoke(tile)
            if (state != null) {
                val label = Reflect.getObjectField(state, "label")
                if (label != null && label.toString().trim().isNotEmpty()) {
                    return label.toString().trim()
                }
            }
        } catch (_: Throwable) {
        }
        try {
            val label = tile.javaClass.getMethod("getTileLabel").invoke(tile)
            if (label != null && label.toString().trim().isNotEmpty()) {
                return label.toString().trim()
            }
        } catch (_: Throwable) {
        }
        return readTileSpec(tile)
    }

    /** `custom(pkg/.Class)` 形态的规格生成占位文案；其他形态原样返回。 */
    fun prettySpecFallback(spec: String): String = CapsuleTileContract.fallbackLabel(spec)

    /**
     * 纯匹配逻辑（精确优先、歧义拒绝）：
     * 1. 精确匹配 Spec；
     * 2. 忽略大小写精确匹配 Spec / 名称；
     * 3. 忽略大小写精确匹配完整类名 / 简单类名；
     * 4. 子串匹配 Spec / 名称 / 类名。
     * 任一层命中多个候选时返回 [TileMatchResult.Ambiguous]，绝不擅自取第一项。
     */
    fun matchTile(entries: List<TileEntry>, query: String): TileMatchResult {
        val q = query.trim()
        if (q.isEmpty()) return TileMatchResult.EmptyQuery

        fun resolve(matches: List<TileEntry>): TileMatchResult? = when {
            matches.isEmpty() -> null
            matches.size == 1 -> TileMatchResult.Matched(matches.single())
            else -> TileMatchResult.Ambiguous(matches)
        }

        resolve(entries.filter { it.spec == q })?.let { return it }
        resolve(entries.filter { it.spec.equals(q, true) || it.label.equals(q, true) })?.let { return it }
        resolve(
            entries.filter {
                it.className.equals(q, true) ||
                    it.className.substringAfterLast('.').equals(q, true)
            },
        )?.let { return it }

        val lowerQ = q.lowercase(Locale.US)
        val fuzzy = entries.filter {
            it.spec.lowercase(Locale.US).contains(lowerQ) ||
                it.label.lowercase(Locale.US).contains(lowerQ) ||
                it.className.lowercase(Locale.US).contains(lowerQ)
        }
        return when (fuzzy.size) {
            0 -> TileMatchResult.NotFound
            1 -> TileMatchResult.Matched(fuzzy.single())
            else -> TileMatchResult.Ambiguous(fuzzy)
        }
    }

    fun ambiguousMessage(query: String, candidates: List<TileEntry>): String {
        val names = candidates.take(3).joinToString("、") {
            it.label.ifBlank { it.spec }
        }
        val more = if (candidates.size > 3) " 等 ${candidates.size} 项" else ""
        return "匹配到多个磁贴，请重新选择：$query（$names$more）"
    }

    fun toggleQsTile(context: Context?, specOrLabel: String?): String {
        val query = specOrLabel?.trim().orEmpty()
        if (query.isEmpty()) return "尚未设置目标快捷磁贴"
        val tileMap = collectLiveTileMap()
        if (tileMap.isEmpty()) return "未捕获到活体磁贴（请先下拉一次控制中心）"

        val entries = tileMap.map { (spec, tile) ->
            TileEntry(spec, readTileLabel(tile), tile.javaClass.name)
        }
        return when (val result = matchTile(entries, query)) {
            TileMatchResult.EmptyQuery -> "尚未设置目标快捷磁贴"
            TileMatchResult.NotFound -> "未找到磁贴：$query"
            is TileMatchResult.Ambiguous -> ambiguousMessage(query, result.candidates)
            is TileMatchResult.Matched -> {
                val match = result.entry
                val target = tileMap[match.spec] ?: return "未找到磁贴：$query"
                val displayLabel = match.label.ifBlank { readTileLabel(target) }
                val invoked = invokeTileClick(target)
                if (invoked) "已触发磁贴：$displayLabel" else "磁贴触发失败：$displayLabel"
            }
        }
    }

    /** 官方磁贴路径的调用结果：反射调用是否成功、点击前状态以及用于后续状态核验的弱引用。 */
    internal data class OfficialActionInvocation(
        val invoked: Boolean,
        val beforeActive: Boolean?,
        val tileRef: WeakReference<Any>?,
    )

    /**
     * 固定开关动作优先走控制中心活体磁贴的官方点击路径，使胶囊操作与控制中心图标状态同步。
     * 磁贴必须处于 RESUMED 监听态才能保证点击读取的状态缓存是新鲜的；控制中心收起后磁贴停止监听，
     * 此时跳过官方点击并返回未触发，让调用方回退直接系统 API，避免第二次点击按旧缓存重复同一目标。
     * 仅表示点击是否已实际触发；最终状态由调用方观察 [CapsuleTileState] 确认，不能把触发成功当成切换成功。
     */
    internal fun invokeOfficialAction(action: String?): OfficialActionInvocation {
        val spec = CapsuleTileContract.officialTileSpec(action) ?: return OfficialActionInvocation(false, null, null)
        return runCatching {
            val tile = collectLiveTileMap()[spec] ?: return@runCatching OfficialActionInvocation(false, null, null)
            if (!CapsuleTileState.isListening(tile)) {
                HookHelper.log("$TAG skip non-listening tile, fallback action=$action spec=$spec")
                return@runCatching OfficialActionInvocation(false, null, null)
            }
            val before = CapsuleTileState.readActive(tile)
            val invoked = invokeTileClick(tile)
            if (invoked) {
                OfficialActionInvocation(true, before, WeakReference(tile))
            } else {
                OfficialActionInvocation(false, before, null)
            }
        }.onFailure { HookHelper.log("$TAG official tile action failed spec=$spec", it) }
            .getOrDefault(OfficialActionInvocation(false, null, null))
    }

    /** 真实反射执行点击；只有调用实际成功才返回 true。 */
    private fun invokeTileClick(tile: Any): Boolean = invoker.invoke(tile)

    // ---------------- tile picker bridge ----------------

    /** 仅在胶囊启用且配置了快捷磁贴手势时动态注册选择器请求接收器。 */
    @Synchronized
    fun ensureTileReceiver(context: Context?) {
        if (context == null || !isNeededForTilePicker()) return
        if (tileReceiver != null) return
        val app = context.applicationContext ?: context
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context?, intent: Intent?) {
                if (intent?.action != CapsuleTileContract.ACTION_REQUEST_TILES) return
                if (!isNeededForTilePicker()) return
                val contextForReply = ctx ?: app
                val uid = runCatching { sentFromUid }.getOrDefault(-1)
                if (!isTrustedRequest(contextForReply, uid, intent)) return
                runCatching { replyTileList(contextForReply) }
                    .onFailure { HookHelper.log("$TAG tile picker reply failed", it) }
            }
        }
        runCatching {
            app.registerReceiver(
                receiver,
                IntentFilter(CapsuleTileContract.ACTION_REQUEST_TILES),
                Context.RECEIVER_EXPORTED,
            )
            tileReceiver = receiver
            receiverContext = WeakReference(app)
            HookHelper.log("$TAG tile picker receiver registered")
        }.onFailure { HookHelper.log("$TAG tile picker receiver register failed", it) }
    }

    @Synchronized
    fun unregisterTileReceiver() {
        val receiver = tileReceiver ?: return
        tileReceiver = null
        val ctx = receiverContext?.get()
        receiverContext = null
        if (ctx != null) {
            runCatching { ctx.unregisterReceiver(receiver) }
                .onFailure { HookHelper.log("$TAG tile picker receiver unregister failed", it) }
        }
    }

    private fun isTrustedRequest(context: Context, senderUid: Int, intent: Intent): Boolean {
        val packages = if (senderUid >= 0) {
            runCatching { context.packageManager.getPackagesForUid(senderUid)?.toList() }.getOrNull()
        } else {
            null
        }
        return CapsuleTileContract.isTrustedSender(
            senderUid = senderUid,
            senderPackages = packages,
            expectedPackage = CapsuleTileContract.MODULE_PACKAGE,
            declaredSource = intent.getStringExtra(CapsuleTileContract.EXTRA_SOURCE_PACKAGE),
        )
    }

    private fun replyTileList(context: Context) {
        val liveEntries = collectLiveTileMap().map { (spec, tile) ->
            TileEntry(spec, readTileLabel(tile), tile.javaClass.name)
        }
        val rawSysuiTiles = runCatching {
            Settings.Secure.getString(context.contentResolver, CapsuleTileContract.SYSUI_QS_TILES_SETTING)
        }.getOrNull()
        val entries = CapsuleTileContract.buildTileReplyEntries(liveEntries, rawSysuiTiles)

        val specs = ArrayList<String>(entries.size)
        val labels = ArrayList<String>(entries.size)
        val classes = ArrayList<String>(entries.size)
        for (entry in entries) {
            specs.add(entry.spec)
            labels.add(entry.label)
            classes.add(entry.className)
        }

        val reply = Intent(CapsuleTileContract.ACTION_TILES_RESULT)
            .setPackage(CapsuleTileContract.MODULE_PACKAGE)
            .putStringArrayListExtra(CapsuleTileContract.EXTRA_TILE_SPECS, specs)
            .putStringArrayListExtra(CapsuleTileContract.EXTRA_TILE_LABELS, labels)
            .putStringArrayListExtra(CapsuleTileContract.EXTRA_TILE_CLASSES, classes)
            .putExtra(CapsuleTileContract.EXTRA_SOURCE_PACKAGE, CapsuleTileContract.TARGET_PACKAGE)
            .addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            val options = BroadcastOptions.makeBasic().apply { setShareIdentityEnabled(true) }
            context.sendBroadcast(reply, null, options.toBundle())
        } else {
            context.sendBroadcast(reply)
        }
    }

    /** 关闭胶囊时释放对宿主 / 磁贴对象的弱引用并注销选择器接收器。 */
    @Synchronized
    fun clearRecords() {
        capture.clearAll()
        val receiver = tileReceiver
        tileReceiver = null
        val ctx = receiverContext?.get()
        receiverContext = null
        if (receiver != null && ctx != null) {
            runCatching { ctx.unregisterReceiver(receiver) }
                .onFailure { HookHelper.log("$TAG tile picker receiver unregister failed", it) }
        }
    }

    /** 取消快捷磁贴手势（胶囊仍启用）时只清磁贴缓存，保留宿主弱引用供选择器提取。 */
    fun clearTileRecords() {
        capture.clearTiles()
    }
}

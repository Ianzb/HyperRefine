package cn.ianzb.hyperrefine.hook.systemui.glass

import android.graphics.Outline
import android.graphics.drawable.Drawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import android.widget.SeekBar
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.glass.HyperLightGlass
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.PluginLoader
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * 控制中心「柔光玻璃」：把二级面板的按钮 / 卡片接入系统同款柔光玻璃。
 *
 * 统一由总开关 [CcGlassKeys.MASTER] 控制。涉及：
 * - 亮度二级：大亮度条；三个圆形按钮改为非详情磁贴，走系统自带 SDF 玻璃（状态与动画由系统处理）
 * - WLAN / 移动数据 / 蓝牙详情：独立卡片和分组列表项
 * - 控制中心音量 / 侧边音量：音量条、静音 / 勿扰圆按钮、定时滑块
 * - 播放器：设备卡片、横向总音量条
 *
 * 所有材质都调用系统自身接口（`MaterialBackgroundExt` / `MiBackgroundStyle` /
 * `MiBlurCompat` / `QSTileItemIconView` 自带方法），不复制任何系统代码。
 */
class CcGlassHook : BaseHook() {

    override val key: String = KEY

    /** 已监听布局的列表容器（避免重复添加 `OnGlobalLayoutListener`）。 */
    private val observedMediaLists = java.util.WeakHashMap<ViewGroup, Boolean>()

    /** 已设置圆形轮廓的设备中心卡片。 */
    private val outlined = java.util.WeakHashMap<View, Boolean>()
    private val pendingGlassDraws = java.util.WeakHashMap<View, Boolean>()
    private val ringerRadii = java.util.WeakHashMap<View, Int>()
    private val bionicsDetailRows = java.util.WeakHashMap<View, Boolean>()
    private val detailTopMargins = java.util.WeakHashMap<View, Pair<Int, Int>>()
    private val detailRows = java.util.WeakHashMap<View, java.lang.ref.WeakReference<Any>>()
    private var ringerResources: Class<*>? = null

    /** 侧边音量已套玻璃的视图及其状态签名。 */
    private val sideVolumeApplied = java.util.WeakHashMap<View, Long>()

    /** 侧边音量控制器已套玻璃的状态签名，跳过高频滑条更新时的重复遍历。 */
    private val sideControllerSignatures = java.util.WeakHashMap<Any, Long>()

    /** 侧边音量玻璃状态代次：每次面板重新展示 / 初始化时自增，强制重套一次。 */
    private var sideVolumeGeneration = 0L

    private val activeVolumeControllers: MutableSet<Any> =
        java.util.Collections.newSetFromMap(java.util.WeakHashMap<Any, Boolean>())
    private val mappedVolumeControllers: MutableSet<Any> =
        java.util.Collections.newSetFromMap(java.util.WeakHashMap<Any, Boolean>())
    private val volumeControllersByView =
        java.util.WeakHashMap<View, java.lang.ref.WeakReference<Any>>()
    private val volumeMotionControllers =
        java.util.WeakHashMap<Any, java.lang.ref.WeakReference<Any>>()
    private val volumeColumnControllers =
        java.util.WeakHashMap<Any, java.lang.ref.WeakReference<Any>>()

    /** `VolumeColumn.setSliderBlendColor` 调用前的 (是否有流状态, lastMuteState)。 */
    private class MuteSnapshot {
        var active = false
        var hadSs = false
        var lastMute: Boolean? = null
    }
    private val volumeMuteSnapshot = object : ThreadLocal<MuteSnapshot>() {
        override fun initialValue(): MuteSnapshot = MuteSnapshot()
    }
    private fun muteSnapshot(): MuteSnapshot =
        volumeMuteSnapshot.get() ?: MuteSnapshot().also { volumeMuteSnapshot.set(it) }

    /** 音量列 / 动画器反射成员缓存，避免高频回调里反复查找。 */
    private var volumeColumnGetView: Method? = null
    private var volumeColumnGetSlider: Method? = null
    private var volumeColumnGetSs: Method? = null
    private var volumeColumnIsExpanded: Method? = null
    private var volumeColumnIsAppVolume: Method? = null
    private var volumeColumnLastMuteField: Field? = null
    private val streamMuteFields = java.util.concurrent.ConcurrentHashMap<Class<*>, Field>()
    private val volumeAnimatorColumnsFields = java.util.concurrent.ConcurrentHashMap<Class<*>, Field>()

    /** 视图 id 资源名缓存：`getResourceEntryName` 较慢，高频遍历中复用。 */
    private val idNameCache = java.util.WeakHashMap<View, String>()

    override fun init() {
        val systemCl = target.classLoader ?: return
        CcGlassApi.initSystem(systemCl)
        PluginLoader.register(key, systemCl) { pluginCl ->
            CcGlassApi.init(pluginCl)
            ringerResources = Reflect.findClassIfExists(RINGER_RES_CLASS, pluginCl)
            hookSecondaryPanels(pluginCl)
            runCatching { hookMediaVolumeSlider(pluginCl) }
                .onFailure { HookHelper.log("$tag: hook media volume slider failed", it) }
            runCatching { hookNotificationMedia(pluginCl) }
                .onFailure { HookHelper.log("$tag: hook notification media failed", it) }
            hookBrightnessTileDetailFlag(pluginCl)
            hookMoreButton(pluginCl)
            hookDetailResources(pluginCl)
            hookDetailItems(systemCl)
            hookToggleItems(systemCl)
            hookCcVolumeCallbacks(pluginCl)
            hookRingerButtons(pluginCl)
            hookTimerItems(pluginCl)
            hookVolumeColumnStyles(pluginCl)
            hookSideVolume(pluginCl)
            hookSideVolumeMotion(pluginCl)
            hookDeviceCenterGlass(pluginCl)
        }
    }

    // ---------------- 二级面板（控制中心插件） ----------------

    private fun hookSecondaryPanels(pluginCl: ClassLoader) {
        val base = Reflect.findClassIfExists(SECONDARY_BASE, pluginCl) ?: return
        base.declaredMethods
            .firstOrNull { it.name == "onSecondaryVisible" && it.parameterCount == 2 }
            ?.let { method ->
                method.isAccessible = true
                runCatching {
                    HookHelper.hookAfter(method) { param ->
                        if ((param.args.getOrNull(0) as? Boolean) != true) return@hookAfter
                        val controller = param.thisObject ?: return@hookAfter
                        // 立即套一次（展开前）；delegate 建好内容、动画开始前再补一次。
                        applySecondary(controller)
                        (call(controller, "getSecondaryPanelContainer") as? View)
                            ?.post { if (master()) runCatching { applySecondary(controller) } }
                    }
                }.onFailure { HookHelper.log("$tag: hook secondary failed", it) }
            }

        // 深浅色 / 尺寸等配置变化后重套，避免切换主题后玻璃丢失。
        base.declaredMethods
            .firstOrNull { it.name == "onConfigurationChanged" && it.parameterCount == 1 }
            ?.let { method ->
                method.isAccessible = true
                runCatching {
                    HookHelper.hookAfter(method) { param ->
                        if (master()) param.thisObject?.let { applySecondary(it) }
                    }
                }.onFailure { HookHelper.log("$tag: hook config change failed", it) }
            }
    }

    private fun applySecondary(controller: Any) {
        if (!master()) return
        val root = call(controller, "getSecondaryPanelContainer") as? View
            ?: call(controller, "getView") as? View
        when (controller.javaClass.simpleName) {
            "BrightnessPanelController" -> if (CcGlassKeys.isEnabled(CcGlassKeys.BRIGHTNESS)) glassBrightness(root)
            "MediaPanelController" -> if (CcGlassKeys.isEnabled(CcGlassKeys.MEDIA)) glassMedia(root)
            "VolumePanelController" -> if (CcGlassKeys.isEnabled(CcGlassKeys.CC_VOLUME)) glassCcVolume(controller, root)
            "DetailPanelController" -> if (CcGlassKeys.isEnabled(CcGlassKeys.NETWORK)) glassDetail(root)
        }
    }

    // ---------------- 亮度二级 ----------------

    /**
     * 亮度面板的三个圆形磁贴按钮官方按「详情磁贴」处理时只套 blend 颜色、不套 SDF 柔光玻璃；
     * 只有非详情磁贴才会走 `MiBackgroundStyle.setMiBackgroundStyle(... DEFAULT/ACTIVATED_GLASS_TOKEN ...)`。
     *
     * 全项目只有 `BrightnessPanelTilesDelegate` 以 `isDetailTile = true` 构造该视图，故仅需在构造前把
     * 该参数改为 `false`，玻璃、开关态与动画即由系统按非详情分支自行完成，无需再手工拼 drawable。
     */
    private fun hookBrightnessTileDetailFlag(pluginCl: ClassLoader) {
        val cls = Reflect.findClassIfExists(TILE_ICON_CLASS, pluginCl) ?: return
        val styledTiles = java.util.WeakHashMap<View, Boolean>()
        val getIcon = Reflect.findMethodIfExists(cls, "getIcon")
        val style = Reflect.findMethodIfExists(
            cls, "applyTileBackgroundStyle", java.lang.Float.TYPE, java.lang.Float.TYPE,
        )
        val ctor = cls.declaredConstructors.firstOrNull { c ->
            c.parameterCount == 4 &&
                c.parameterTypes[0] == android.content.Context::class.java &&
                c.parameterTypes[1] == android.content.Context::class.java &&
                c.parameterTypes[2] == java.lang.Boolean.TYPE &&
                c.parameterTypes[3] == java.lang.Boolean.TYPE
        } ?: return
        ctor.isAccessible = true
        runCatching {
            // (pluginContext, sysUIContext, card, isDetailTile) -> isDetailTile = false
            HookHelper.intercept(ctor) { chain ->
                if (!CcGlassKeys.isEnabled(CcGlassKeys.BRIGHTNESS) || chain.args.getOrNull(3) != true) {
                    return@intercept chain.proceed()
                }
                val args = chain.args.toTypedArray()
                args[3] = false
                val result = chain.proceed(args)
                (chain.thisObject as? View)?.let { styledTiles[it] = true }
                result
            }
            if (style != null && getIcon != null) HookHelper.hookBefore(style) { param ->
                val tile = param.thisObject as? View ?: return@hookBefore
                if (styledTiles[tile] != true) return@hookBefore
                val icon = getIcon.invoke(tile) as? View ?: return@hookBefore
                val activeProgress = param.args.getOrNull(0) as? Float ?: return@hookBefore
                if (!CcGlassKeys.isEnabled(CcGlassKeys.BRIGHTNESS)) {
                    HyperLightGlass.release(icon)
                    return@hookBefore
                }
                HyperLightGlass.manage(
                    icon, HyperLightGlass.Scene.DEFAULT, HyperLightGlass.Tint.CONTROL_CENTER_OFF,
                    preserveNative = activeProgress > 0f,
                )
            }
        }.onFailure { HookHelper.log("$tag: hook brightness tile ctor failed", it) }
    }

    private fun glassBrightness(root: View?) {
        // 大亮度条轨道；主题 / 配置切换后系统会重绘，稍后再补一次。
        applyBrightnessSlider(root)
        root?.postDelayed({ if (CcGlassKeys.isEnabled(CcGlassKeys.BRIGHTNESS)) applyBrightnessSlider(root) }, 300L)
    }

    private fun applyBrightnessSlider(root: View?) {
        byId(root, SLIDER_IDS)
    }

    // ---------------- 详情面板（WLAN / 移动数据 / 蓝牙） ----------------

    private fun hookDetailItems(systemCl: ClassLoader) {
        val cls = Reflect.findClassIfExists(DETAIL_ADAPTER_CLASS, systemCl) ?: return
        val method = cls.declaredMethods.firstOrNull {
            it.name == "updateSelectableItemBackground" && it.parameterCount == 2
        } ?: return
        method.isAccessible = true
        runCatching {
            HookHelper.hookAfter(method) { param ->
                val view = param.args.getOrNull(1) as? View ?: return@hookAfter
                val index = param.args.getOrNull(0) as? Int
                val adapter = param.thisObject ?: return@hookAfter
                detailRows.remove(view)
                if (CcGlassKeys.isEnabled(CcGlassKeys.NETWORK)) applyDetailGlass(view, index, adapter) else applyDetailTopGap(view, 0)
            }
        }.onFailure { HookHelper.log("$tag: hook detail items failed", it) }
    }

    private fun isConnectionDetail(content: Any): Boolean {
        val suffix = Reflect.callMethod(content, "getSuffix") as? String ?: return false
        return suffix == "Wifi" || suffix == "Cellular" || suffix == "Bluetooth"
    }

    /**
     * 移动网络（SIM）详情里的「5G 网络」开关卡片是一个 `ToggleItem`：系统的
     * [updateSelectableItemBackground] 对非 `SelectableItem` 会直接 `return`，因此该卡片
     * 不会走玻璃分支。这里在该卡片绑定完成后，套用与详情页「更多设置」按钮一致的
     * 柔光玻璃材质（`DefaultContentBgMaterialToken`），并按分组位置设置圆角
     * （`ToggleItem` 恒为单项，四角皆圆）。
     */
    private fun hookToggleItems(systemCl: ClassLoader) {
        val cls = Reflect.findClassIfExists(DETAIL_ADAPTER_CLASS, systemCl)
        if (cls == null) {
            HookHelper.log("$tag: hookToggleItems $DETAIL_ADAPTER_CLASS not found")
            return
        }
        val methods = cls.declaredMethods.filter {
            it.name == "onBindViewHolder" && it.parameterCount == 2 &&
                it.parameterTypes[0].name.endsWith("\$ItemHolder")
        }
        methods.forEach { method ->
            method.isAccessible = true
            runCatching {
                HookHelper.hookAfter(method) { param ->
                    if (!CcGlassKeys.isEnabled(CcGlassKeys.NETWORK)) return@hookAfter
                    val holder = param.args.getOrNull(0) ?: return@hookAfter
                    val index = param.args.getOrNull(1) as? Int ?: return@hookAfter
                    val adapter = param.thisObject ?: return@hookAfter
                    val content = Reflect.getObjectField(adapter, "this\$0") ?: return@hookAfter
                    // 仅处理移动网络详情里的开关项（本模块注入的「5G 网络」）。
                    if (Reflect.getObjectField(content, "suffix") != "Cellular") return@hookAfter
                    val items = Reflect.getObjectField(content, "items") as? Array<*> ?: return@hookAfter
                    val item = items.getOrNull(index) ?: return@hookAfter
                    if (!item.javaClass.name.endsWith("ToggleItem")) return@hookAfter
                    val view = Reflect.getObjectField(holder, "itemView") as? View ?: return@hookAfter
                    applyToggleGlass(view)
                    view.post { if (CcGlassKeys.isEnabled(CcGlassKeys.NETWORK)) runCatching { applyToggleGlass(view) } }
                }
            }.onFailure { HookHelper.log("$tag: hook toggle items failed", it) }
        }
    }

    /** 5G 开关卡片：与「更多设置」按钮同款柔光玻璃材质（`DefaultContentBgMaterialToken`）。 */
    private fun applyToggleGlass(view: View): Boolean {
        // 系统在绑定 ToggleItem 时已按 `universalCornerRadius` 设置好圆角轮廓，这里只需换材质背景。
        view.background = null
        return CcGlassApi.apply(view, TOKEN_GLASS)
    }

    private fun applyDetailGlass(view: View, index: Int?, adapter: Any) {
        runCatching {
            val content = Reflect.getObjectField(adapter, "this\$0") ?: return
            val groups = Reflect.getObjectField(adapter, "groupTypeMap") as? android.util.SparseIntArray ?: return
            val groupType = index?.let { groups.get(it) } ?: return
            val connectionDetail = isConnectionDetail(content)
            if (connectionDetail && groupType in 1..4) {
                prepareDetailCard(view, groupType, content)
                detailRows[view] = java.lang.ref.WeakReference(content)
                applyBeforeGlassDraw(view, CcGlassKeys.NETWORK) {
                    detailRows[view]?.get()?.let { applyDetailMaterial(view, it) }
                    true
                }
            } else {
                applyDetailTopGap(view, 0)
                if (bionicsDetailRows.remove(view) == true) CcGlassApi.clearBionicsStyle(view)
                if (groupType in 1..4 && !view.isSelected) applyDetailBlend(view, content)
            }
        }.onFailure { HookHelper.log("$tag: detail glass failed", it) }
    }

    private fun prepareDetailCard(view: View, groupType: Int, content: Any) {
        // 绑定阶段设置间距，让 RecyclerView 在第一次测量时就预留空间。
        val gap = if (groupType == 3 || groupType == 4) {
            (4f * view.resources.displayMetrics.density + 0.5f).toInt()
        } else 0
        applyDetailTopGap(view, gap)
        if (groupType == 1) return
        val radius = Reflect.getObjectField(content, "universalCornerRadius") as? Float ?: return
        view.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, outline: android.graphics.Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, radius)
            }
        }
        view.clipToOutline = true
    }

    private fun applyDetailMaterial(view: View, content: Any) {
        if (view.width <= 0 || view.height <= 0) return
        runCatching {
            val selected = view.isSelected
            val applied = CcGlassApi.applyDetailBionicsStyle(view, selected)
            if (applied) {
                bionicsDetailRows[view] = true
            } else {
                if (bionicsDetailRows.remove(view) == true) CcGlassApi.clearBionicsStyle(view)
                applyDetailBlend(view, content)
            }
        }.onFailure { HookHelper.log("$tag: detail glass failed", it) }
    }

    private fun applyDetailBlend(view: View, content: Any) {
        val arrayId = Reflect.callMethod(content, "getBlendColorsArrayId", view.isSelected) as? Int ?: return
        CcGlassApi.forceBlurGlass(view, view.resources.getIntArray(arrayId))
    }

    private fun applyDetailTopGap(view: View, gap: Int) {
        val params = view.layoutParams as? ViewGroup.MarginLayoutParams ?: return
        val previous = detailTopMargins[view]
        val base = if (previous?.second == params.topMargin) previous.first else params.topMargin
        val target = base + gap
        if (gap == 0) detailTopMargins.remove(view) else detailTopMargins[view] = base to target
        if (params.topMargin == target) return
        params.topMargin = target
        view.layoutParams = params
    }

    /** 详情面板补「更多设置」按钮玻璃（列表项由 [hookDetailItems] 处理）。 */
    private fun glassDetail(root: View?) {
        if (root == null) return
        traverse(root) { child -> if (idName(child) == "more_button") glass(child) }
    }

    // ---------------- 播放器 ----------------

    private fun hookNotificationMedia(pluginCl: ClassLoader) {
        val content = Reflect.findClassIfExists(MEDIA_CONTENT_CLASS, pluginCl) ?: return
        HookHelper.hookAfter(content.getDeclaredMethod("onAttachedToWindow")) { param ->
            val root = param.thisObject as? View ?: return@hookAfter
            if (mediaScene(root) == CcGlassKeys.NOTIFICATION_MEDIA && CcGlassKeys.isEnabled(CcGlassKeys.NOTIFICATION_MEDIA)) {
                glassMedia(root)
            }
        }
    }

    private fun mediaScene(view: View): String =
        if (generateSequence(view) { it.parent as? View }.any {
            it.javaClass.name == NOTIFICATION_MEDIA_HOST_CLASS
        }) CcGlassKeys.NOTIFICATION_MEDIA else CcGlassKeys.MEDIA

    private val styledMediaVolumeSliders = java.util.WeakHashMap<View, Boolean>()

    private fun mediaGlassScene(view: View) = if (mediaScene(view) == CcGlassKeys.NOTIFICATION_MEDIA) {
        HyperLightGlass.Scene.NOTIFICATION
    } else HyperLightGlass.Scene.DEFAULT

    private fun hookMediaVolumeSlider(pluginCl: ClassLoader) {
        val header = Reflect.findClassIfExists(MEDIA_HEADER_CLASS, pluginCl) ?: return
        val volumeBar = header.declaredFields.singleOrNull {
            it.name == "volumeBar" && SeekBar::class.java.isAssignableFrom(it.type)
        }?.apply { isAccessible = true } ?: return
        val applyMaterial = header.getDeclaredMethod("applyMaterialBackground")
        val refreshSlider: (Any?) -> Unit = { obj ->
            val slider = obj?.let { runCatching { volumeBar.get(it) as? SeekBar }.getOrNull() }
            if (slider != null && usesVolumeGlass(slider)) scheduleMediaVolumeSlider(slider)
        }
        HookHelper.hookAfter(applyMaterial) { param ->
            if (!CcGlassKeys.isEnabled(CcGlassKeys.MEDIA) &&
                !CcGlassKeys.isEnabled(CcGlassKeys.NOTIFICATION_MEDIA)
            ) return@hookAfter
            val slider = runCatching { volumeBar.get(param.thisObject) as? SeekBar }.getOrNull()
                ?: return@hookAfter
            // Resolve the host after attachment and wait for the track's own layout.
            scheduleMediaVolumeSlider(slider)
        }
        // The host can refresh native mix colors independently of the initial bind.
        Reflect.findMethodIfExists(header, "updateSeekBarBlur")?.let { refresh ->
            HookHelper.hookAfter(refresh) { param -> refreshSlider(param.thisObject) }
        }
        header.declaredMethods.filter {
            it.name == "onMaterialChanged" && it.parameterCount == 1
        }.forEach { method ->
            method.isAccessible = true
            runCatching {
                HookHelper.hookAfter(method) { param -> refreshSlider(param.thisObject) }
            }.onFailure { HookHelper.log("$tag: hook onMaterialChanged failed", it) }
        }
        Reflect.findMethodIfExists(android.widget.ProgressBar::class.java, "setProgressDrawable", Drawable::class.java)
            ?.let { refresh ->
                HookHelper.intercept(refresh) { chain ->
                    val result = chain.proceed()
                    val slider = chain.thisObject as? SeekBar
                    if (slider != null && volumeBar.type.isInstance(slider) && usesVolumeGlass(slider)) {
                        scheduleMediaVolumeSlider(slider)
                    }
                    result
                }
            }
        val seekBarBase = volumeBar.type.superclass
        if (seekBarBase != null) {
            Reflect.findMethodIfExists(seekBarBase, "drawableStateChanged")?.let { stateChanged ->
                HookHelper.intercept(stateChanged) { chain ->
                    val result = chain.proceed()
                    val slider = chain.thisObject as? SeekBar
                    if (slider != null && volumeBar.type.isInstance(slider) && usesVolumeGlass(slider)) {
                        if (styledMediaVolumeSliders[slider] == true) {
                            // Miuix resets alpha on the whole LayerDrawable during drawable state updates.
                            val track = mediaVolumeTrack(slider)
                            if (track != null && track.alpha != 0) track.alpha = 0
                        }
                    }
                    result
                }
            }
        }
        Reflect.findMethodIfExists(volumeBar.type, "onTouchEvent", android.view.MotionEvent::class.java)?.let { touch ->
            HookHelper.hookAfter(touch) { param ->
                val slider = param.thisObject as? SeekBar ?: return@hookAfter
                val event = param.args.firstOrNull() as? android.view.MotionEvent ?: return@hookAfter
                if (event.actionMasked == android.view.MotionEvent.ACTION_MOVE) return@hookAfter
                if (usesVolumeGlass(slider)) scheduleMediaVolumeSlider(slider)
            }
        }
    }

    private fun usesVolumeGlass(slider: SeekBar): Boolean =
        slider.isAttachedToWindow && CcGlassKeys.isEnabled(mediaScene(slider))

    private fun scheduleMediaVolumeSlider(slider: SeekBar) {
        applyBeforeGlassDraw(
            slider,
            scene = { mediaScene(slider) },
            ready = { mediaVolumeTrack(slider)?.bounds?.isEmpty == false },
            applyOnLayout = true,
        ) { applyMediaVolumeSlider(slider) }
    }

    private fun mediaVolumeTrack(slider: SeekBar) =
        (slider.progressDrawable as? LayerDrawable)?.findDrawableByLayerId(android.R.id.background)

    private fun applyMediaVolumeSlider(slider: SeekBar): Boolean {
        val layers = slider.progressDrawable as? LayerDrawable ?: return false
        val track = mediaVolumeTrack(slider) ?: return false
        if (track.bounds.isEmpty) return false
        if (!CcGlassApi.canApplyDetailBionicsStyle()) return false
        val token = CcGlassApi.bionics(TOKEN_DEFAULT) ?: return false
        val originalOutline = slider.outlineProvider
        slider.outlineProvider = MEDIA_VOLUME_TRACK_OUTLINE
        CcGlassApi.setSdfSize(slider, track.bounds.width(), track.bounds.height())
        if (!CcGlassApi.applyStyle(slider, token, mediaGlassScene(slider))) {
            slider.outlineProvider = originalOutline
            return false
        }
        // The native SeekBar refreshes its colors after binding. Alpha is separate from
        // that color state, so only the inactive drawable stays hidden across refreshes.
        styledMediaVolumeSliders[slider] = true
        layers.mutate()
        layers.findDrawableByLayerId(android.R.id.background)?.alpha = 0
        slider.invalidateOutline()
        return true
    }

    private fun glassMedia(root: View?) {
        if (root == null) return
        val list = (call(root, "getMRecycler") ?: findList(root)) as? ViewGroup ?: return
        applyDeviceCards(list)
        if (observedMediaLists.put(list, true) == true) return
        val watcher = object : View.OnAttachStateChangeListener, ViewTreeObserver.OnGlobalLayoutListener {
            private var observer: ViewTreeObserver? = null

            override fun onViewAttachedToWindow(view: View) {
                observer = view.viewTreeObserver.also { it.addOnGlobalLayoutListener(this) }
            }

            override fun onViewDetachedFromWindow(view: View) {
                observer?.takeIf { it.isAlive }?.removeOnGlobalLayoutListener(this)
                observer = null
            }

            override fun onGlobalLayout() {
                runCatching { applyDeviceCards(list) }
                    .onFailure { HookHelper.log("$tag: media glass layout update failed", it) }
            }
        }
        list.addOnAttachStateChangeListener(watcher)
        if (list.isAttachedToWindow) watcher.onViewAttachedToWindow(list)
    }

    private fun applyDeviceCards(list: ViewGroup) {
        if (!CcGlassKeys.isEnabled(mediaScene(list))) return
        mediaDeviceCards(list).forEach(::applyDeviceCard)
    }

    private fun mediaDeviceCards(list: ViewGroup): List<View> =
        (0 until list.childCount).mapNotNull(list::getChildAt)
            .filter { it.isClickable && it !is android.widget.TextView }

    private fun applyDeviceCard(child: View) {
        // 尺寸为 0 时等下一帧布局完成后再套，避免按 0 尺寸算出错误参数（过饱和 / 不透明）。
        if (child.width == 0 || child.height == 0) {
            applyBeforeGlassDraw(child, scene = { mediaScene(child) }) {
                if (child.parent is ViewGroup && child.isClickable) applyDeviceCard(child)
                true
            }
            return
        }
        child.background = null
        if (child.isSelected) {
            // 当前设备：激活柔光玻璃（白色）。
            CcGlassApi.applyStyle(
                child, CcGlassApi.bionics(TOKEN_ACTIVATED), mediaGlassScene(child), preserveNative = true,
            )
        } else {
            // 其它设备：与控制中心一级媒体卡片同款材质 token。
            CcGlassApi.apply(child, "MediaItemToken", mediaGlassScene(child))
        }
    }

    // ---------------- 音量（控制中心 + 侧边） ----------------

    private fun glassCcVolume(controller: Any, root: View?) {
        refreshCcVolume(controller, root)
    }

    private fun refreshCcVolume(source: Any, root: View? = null) {
        if (!CcGlassKeys.isEnabled(CcGlassKeys.CC_VOLUME)) return
        val vvc = volumePanelVvc(source)
        val delegate = volumePanelDelegate(source)
        volumePanelColumns(source).forEach {
            styleVolumeColumn(it, HyperLightGlass.Scene.DEFAULT, signature = null, force = true)
        }
        val expanded = (vvc?.let {
            runCatching { Reflect.getObjectField(it, "mExpanded") }.getOrNull()
        } as? Boolean) ?: true
        val ringer = runCatching {
            (delegate?.let { call(it, "getRingModeLayout") } as? View)
                ?: (delegate?.let { call(it, "getRingerModeLayout") } as? View)
                ?: (vvc?.let { call(it, "getVolumeRingerModeLayout") } as? View)
        }.getOrNull() ?: root
        if (ringer != null) {
            glassRinger(
                ringer, expanded, needDialog = false,
                scene = HyperLightGlass.Scene.DEFAULT, signature = null, force = true,
            )
        }
        glassTimerSlider(ringer ?: root, HyperLightGlass.Scene.DEFAULT, signature = null, force = true)
    }

    private fun hookCcVolumeCallbacks(pluginCl: ClassLoader) {
        Reflect.findClassIfExists(CC_VOLUME_DELEGATE, pluginCl)?.let { cls ->
            cls.declaredMethods.filter {
                (it.name == "onMaterialModeChanged" && it.parameterCount == 0) ||
                    (it.name == "prepareShow" && it.parameterCount == 1) ||
                    (it.name == "initView" && it.parameterCount == 0)
            }.forEach { method ->
                method.isAccessible = true
                runCatching {
                    HookHelper.hookAfter(method) { param ->
                        if (!CcGlassKeys.isEnabled(CcGlassKeys.CC_VOLUME)) return@hookAfter
                        val delegate = param.thisObject ?: return@hookAfter
                        val root = delegateRoot(delegate)
                        val apply = {
                            runCatching { refreshCcVolume(delegate, root) }
                                .onFailure { HookHelper.log("$tag: refresh cc volume failed", it) }
                        }
                        apply()
                        root?.post { if (CcGlassKeys.isEnabled(CcGlassKeys.CC_VOLUME)) apply() }
                    }
                }.onFailure { HookHelper.log("$tag: hook VolumePanelDelegate.${method.name} failed", it) }
            }
        }
        Reflect.findClassIfExists(CC_VOLUME_ANIMATOR, pluginCl)?.let { cls ->
            cls.declaredMethods.filter { it.name == "frameCallback" && it.parameterCount == 0 }
                .forEach { method ->
                    method.isAccessible = true
                    runCatching {
                        HookHelper.hookAfter(method) { param ->
                            if (!CcGlassKeys.isEnabled(CcGlassKeys.CC_VOLUME)) return@hookAfter
                            val animator = param.thisObject ?: return@hookAfter
                            animatorColumns(animator).forEach { column ->
                                val view = column?.let(::columnViewOf) ?: return@forEach
                                // 官方动画每帧重写玻璃底层 alpha / 轮廓；只清层，不清材质避免逐帧反射。
                                VolumeColumnGlass.clearNativeLayers(view, clearMaterial = false)
                            }
                        }
                    }.onFailure { HookHelper.log("$tag: hook VolumePanelAnimator.frameCallback failed", it) }
                }
            cls.declaredMethods.filter { it.name == "onAnimComplete" && it.parameterCount == 0 }
                .forEach { method ->
                    method.isAccessible = true
                    runCatching {
                        HookHelper.hookAfter(method) { param ->
                            if (!CcGlassKeys.isEnabled(CcGlassKeys.CC_VOLUME)) return@hookAfter
                            val animator = param.thisObject ?: return@hookAfter
                            animatorColumns(animator).forEach { column ->
                                val view = column?.let(::columnViewOf) ?: return@forEach
                                VolumeColumnGlass.clearNativeLayers(view, clearMaterial = true)
                            }
                            val controller = resolveAnimatorController(animator) ?: return@hookAfter
                            val root = call(controller, "getSecondaryPanelContainer") as? View
                                ?: call(controller, "getView") as? View
                            runCatching { refreshCcVolume(controller, root) }
                                .onFailure { HookHelper.log("$tag: refresh cc volume after anim failed", it) }
                        }
                    }.onFailure { HookHelper.log("$tag: hook VolumePanelAnimator.onAnimComplete failed", it) }
                }
        }
    }

    private fun delegateRoot(delegate: Any): View? {
        val binding = runCatching { Reflect.getObjectField(delegate, "binding") }.getOrNull() ?: return null
        return runCatching { Reflect.getObjectField(binding, "volumeContainer") as? View }.getOrNull()
    }

    private fun volumePanelVvc(source: Any?): Any? {
        val obj = source ?: return null
        if (runCatching { Reflect.getObjectField(obj, "mColumns") }.isSuccess &&
            runCatching { Reflect.getObjectField(obj, "mVolumeView") }.isSuccess
        ) return obj
        runCatching { Reflect.getObjectField(obj, "volumePanelViewController") as? Any }
            .getOrNull()?.let { return it }
        val delegate = call(obj, "getDelegate") ?: return null
        runCatching { Reflect.getObjectField(delegate, "volumePanelViewController") as? Any }
            .getOrNull()?.let { return it }
        if (runCatching { Reflect.getObjectField(delegate, "mColumns") }.isSuccess) return delegate
        return null
    }

    private fun volumePanelDelegate(source: Any?): Any? {
        val obj = source ?: return null
        if (runCatching { Reflect.getObjectField(obj, "volumePanelViewController") }.isSuccess) return obj
        return call(obj, "getDelegate")
    }

    private fun volumePanelColumns(source: Any): List<Any> {
        val vvc = volumePanelVvc(source)
        val delegate = volumePanelDelegate(source)
        val result = ArrayList<Any>()
        fun addAll(value: Any?) {
            (value as? List<*>)?.forEach { item ->
                if (item != null && result.none { it === item }) result.add(item)
            }
        }
        addAll(vvc?.let { call(it, "getColumns") })
        addAll(delegate?.let { call(it, "getVisibleColumns") })
        return result
    }

    private fun resolveAnimatorController(animator: Any): Any? {
        for (field in listOf("volumePanelController", "contentController")) {
            val holder = runCatching { Reflect.getObjectField(animator, field) }.getOrNull() ?: continue
            val value = runCatching { Reflect.callMethod(holder, "get") }.getOrNull() ?: holder
            if (volumePanelVvc(value) != null) return value
        }
        return null
    }

    private fun hookSideVolume(pluginCl: ClassLoader) {
        val cls = Reflect.findClassIfExists(SIDE_VOLUME_CONTROLLER, pluginCl) ?: return
        cls.declaredMethods.filter { it.name in SIDE_VOLUME_METHODS }.forEach { method ->
            method.isAccessible = true
            val hot = method.name in SIDE_HOT_METHODS
            runCatching {
                HookHelper.hookAfter(method) { param ->
                    val controller = param.thisObject ?: return@hookAfter
                    rememberVolumeController(controller, rescan = !hot)
                    if (isCcVolumeController(controller)) {
                        if (method.name == "initColumn") {
                            param.args.getOrNull(0)?.let { column ->
                                registerVolumeColumn(column, controller)
                                if (CcGlassKeys.isEnabled(CcGlassKeys.CC_VOLUME)) {
                                    styleVolumeColumn(column, HyperLightGlass.Scene.DEFAULT, signature = null, force = true)
                                }
                            }
                        }
                        if (CcGlassKeys.isEnabled(CcGlassKeys.CC_VOLUME) && method.name in CC_VVC_REFRESH_METHODS) {
                            val root = call(controller, "getVolumeContentBg") as? View
                            runCatching { refreshCcVolume(controller, root) }
                                .onFailure { HookHelper.log("$tag: refresh cc volume failed", it) }
                        }
                        return@hookAfter
                    }
                    if (!CcGlassKeys.isEnabled(CcGlassKeys.SIDE_VOLUME)) {
                        sideControllerSignatures.remove(controller)
                        return@hookAfter
                    }
                    // 面板重新展示 / 初始化 / 材质变化属于低频结构事件，强制整轮重套一次。
                    if (method.name in SIDE_STRUCTURAL_METHODS) sideVolumeGeneration++
                    if (method.name == "initColumn") {
                        param.args.getOrNull(0)?.let { column ->
                            registerVolumeColumn(column, controller)
                            styleVolumeColumn(
                                column, HyperLightGlass.Scene.VOLUME,
                                signature = currentSideSignature(controller), force = true,
                            )
                        }
                    }
                    applySideVolume(controller, allowSkip = hot)
                }
            }.onFailure { HookHelper.log("$tag: hook side volume ${method.name} failed", it) }
        }
    }

    private fun hookSideVolumeMotion(pluginCl: ClassLoader) {
        val cls = Reflect.findClassIfExists(VOLUME_DIALOG_MOTION, pluginCl) ?: return
        cls.declaredMethods.filter { it.name == "updateExpandBgState" && it.parameterCount == 0 }
            .forEach { method ->
                method.isAccessible = true
                runCatching {
                    HookHelper.hookAfter(method) { param ->
                        val motion = param.thisObject ?: return@hookAfter
                        val expanded = runCatching { Reflect.getObjectField(motion, "mExpanded") }
                            .getOrNull() as? Boolean ?: false
                        if (!expanded) return@hookAfter
                        val controller = runCatching {
                            resolveControllerByVolumeView(Reflect.getObjectField(motion, "mVolumeView"))
                        }.getOrNull()
                            ?: synchronized(volumeMotionControllers) { volumeMotionControllers[motion]?.get() }
                            ?: return@hookAfter
                        if (isCcVolumeController(controller) ||
                            !CcGlassKeys.isEnabled(CcGlassKeys.SIDE_VOLUME)
                        ) return@hookAfter
                        val root = call(controller, "getVolumeContentBg") as? View ?: return@hookAfter
                        styleSidePanelBg(root, currentSideSignature(controller), force = true)
                    }
                }.onFailure { HookHelper.log("$tag: hook motion updateExpandBgState failed", it) }
            }
    }

    private fun hookVolumeColumnStyles(pluginCl: ClassLoader) {
        val cls = Reflect.findClassIfExists(VOLUME_COLUMN_CLASS, pluginCl) ?: return
        volumeColumnGetView = findZeroArgMethod(cls, "getView")
        volumeColumnGetSlider = findZeroArgMethod(cls, "getSlider")
        volumeColumnGetSs = findZeroArgMethod(cls, "getSs")
        volumeColumnIsExpanded = findZeroArgMethod(cls, "isExpanded")
        volumeColumnIsAppVolume = findZeroArgMethod(cls, "isAppVolume")
        volumeColumnLastMuteField = findField(cls, "lastMuteState")
        cls.declaredMethods.filter {
            it.name == "setSliderBlendColor" && it.parameterCount == 1 ||
                it.name == "initSliderStyle" && it.parameterCount == 0 ||
                it.name == "onMaterialModeChanged" && it.parameterCount == 0
        }.forEach { method ->
            method.isAccessible = true
            runCatching {
                if (method.name == "setSliderBlendColor") {
                    HookHelper.hookBefore(method) { param ->
                        val column = param.thisObject ?: return@hookBefore
                        val snapshot = muteSnapshot()
                        snapshot.active = true
                        snapshot.hadSs = columnSs(column) != null
                        snapshot.lastMute = columnLastMute(column)
                    }
                    HookHelper.hookAfter(method) { param ->
                        val column = param.thisObject ?: return@hookAfter
                        val snapshot = muteSnapshot()
                        val hadSnapshot = snapshot.active
                        snapshot.active = false
                        val targetExpanded = param.args.getOrNull(0) as? Boolean ?: return@hookAfter
                        val expanded = columnExpanded(column) ?: return@hookAfter
                        val appVolume = columnAppVolume(column) ?: false
                        val ss = columnSs(column)
                        val muted = ss?.let(::streamMuted)
                        val ssWasMissing = hadSnapshot && !snapshot.hadSs
                        val muteChanged = hadSnapshot && muted != null && snapshot.lastMute != muted
                        if (expanded == targetExpanded && !appVolume && !ssWasMissing && ss != null && !muteChanged) {
                            return@hookAfter
                        }
                        reapplyOwnedColumn(column)
                    }
                } else {
                    HookHelper.hookAfter(method) { param ->
                        param.thisObject?.let { reapplyOwnedColumn(it) }
                    }
                }
            }.onFailure { HookHelper.log("$tag: hook VolumeColumn.${method.name} failed", it) }
        }
    }

    private fun findZeroArgMethod(type: Class<*>, name: String): Method? {
        var current: Class<*>? = type
        while (current != null) {
            runCatching { current.getDeclaredMethod(name) }.getOrNull()?.let {
                it.isAccessible = true
                return it
            }
            current = current.superclass
        }
        return null
    }

    private fun findField(type: Class<*>, name: String): Field? {
        var current: Class<*>? = type
        while (current != null) {
            runCatching { current.getDeclaredField(name) }.getOrNull()?.let {
                it.isAccessible = true
                return it
            }
            current = current.superclass
        }
        return null
    }

    private fun invokeColumn(method: Method?, column: Any, name: String): Any? =
        if (method != null) runCatching { method.invoke(column) }.getOrNull()
        else call(column, name)

    private fun columnViewOf(column: Any): View? =
        invokeColumn(volumeColumnGetView, column, "getView") as? View

    private fun columnSliderOf(column: Any): View? =
        invokeColumn(volumeColumnGetSlider, column, "getSlider") as? View

    private fun columnSs(column: Any): Any? =
        invokeColumn(volumeColumnGetSs, column, "getSs")

    private fun columnExpanded(column: Any): Boolean? =
        invokeColumn(volumeColumnIsExpanded, column, "isExpanded") as? Boolean

    private fun columnAppVolume(column: Any): Boolean? =
        invokeColumn(volumeColumnIsAppVolume, column, "isAppVolume") as? Boolean

    private fun columnLastMute(column: Any): Boolean? {
        val field = volumeColumnLastMuteField
        return if (field != null) runCatching { field.get(column) }.getOrNull() as? Boolean
        else runCatching { Reflect.getObjectField(column, "lastMuteState") }.getOrNull() as? Boolean
    }

    private fun streamMuted(streamState: Any): Boolean? {
        val type = streamState.javaClass
        val field = streamMuteFields[type] ?: findField(type, "muted")?.also { streamMuteFields[type] = it }
        return if (field != null) runCatching { field.get(streamState) }.getOrNull() as? Boolean
        else runCatching { Reflect.getObjectField(streamState, "muted") }.getOrNull() as? Boolean
    }

    private fun animatorColumns(animator: Any): List<*> {
        val type = animator.javaClass
        val field = volumeAnimatorColumnsFields[type]
            ?: findField(type, "volumeColumnList")?.also { volumeAnimatorColumnsFields[type] = it }
        val value = if (field != null) runCatching { field.get(animator) }.getOrNull()
        else runCatching { Reflect.getObjectField(animator, "volumeColumnList") }.getOrNull()
        return (value as? List<*>).orEmpty()
    }

    private fun rememberVolumeController(controller: Any, rescan: Boolean = true) {
        synchronized(activeVolumeControllers) { activeVolumeControllers.add(controller) }
        val firstMapping = synchronized(mappedVolumeControllers) { mappedVolumeControllers.add(controller) }
        if (firstMapping) {
            val volumeView = runCatching { Reflect.getObjectField(controller, "mVolumeView") }
                .getOrNull() as? View ?: call(controller, "getVolumeContent") as? View
            if (volumeView != null) {
                synchronized(volumeControllersByView) {
                    volumeControllersByView[volumeView] = java.lang.ref.WeakReference(controller)
                }
                val motion = runCatching { Reflect.getObjectField(volumeView, "mMotion") }.getOrNull()
                if (motion != null) {
                    synchronized(volumeMotionControllers) {
                        volumeMotionControllers[motion] = java.lang.ref.WeakReference(controller)
                    }
                }
            }
        }
        if (!rescan && !firstMapping) return
        val columns = ArrayList<Any>()
        (call(controller, "getColumns") as? List<*>)?.forEach { if (it != null) columns.add(it) }
        runCatching { Reflect.getObjectField(controller, "mTempColumn") }.getOrNull()?.let { columns.add(it) }
        columns.forEach { registerVolumeColumn(it, controller) }
    }

    private fun registerVolumeColumn(column: Any, controller: Any) {
        synchronized(volumeColumnControllers) {
            if (volumeColumnControllers[column]?.get() === controller) return
            volumeColumnControllers[column] = java.lang.ref.WeakReference(controller)
        }
    }

    private fun controllerForColumn(column: Any): Any? {
        synchronized(volumeColumnControllers) { volumeColumnControllers[column]?.get() }?.let { return it }
        val controllers = synchronized(activeVolumeControllers) { activeVolumeControllers.toList() }
        for (controller in controllers) {
            val columns = call(controller, "getColumns") as? List<*>
            val temp = runCatching { Reflect.getObjectField(controller, "mTempColumn") }.getOrNull()
            if (columns?.any { it === column } == true || temp === column) {
                registerVolumeColumn(column, controller)
                return controller
            }
        }
        return null
    }

    private fun resolveControllerByVolumeView(view: Any?): Any? {
        val v = view as? View ?: return null
        return synchronized(volumeControllersByView) { volumeControllersByView[v]?.get() }
    }

    private fun isCcVolumeController(controller: Any): Boolean {
        val cc = runCatching { Reflect.getObjectField(controller, "isControlCenterPanel") }
            .getOrNull() as? Boolean
        if (cc == true) return true
        val needDialog = runCatching { Reflect.getObjectField(controller, "mNeedShowDialog") }
            .getOrNull() as? Boolean
        return needDialog == false
    }

    private fun currentSideSignature(controller: Any): Long {
        val expanded = runCatching { Reflect.getObjectField(controller, "mExpanded") }
            .getOrNull() as? Boolean ?: false
        return (sideVolumeGeneration shl 1) or (if (expanded) 1L else 0L)
    }

    private fun applySideVolume(controller: Any, allowSkip: Boolean = false, force: Boolean = false) {
        if (!CcGlassKeys.isEnabled(CcGlassKeys.SIDE_VOLUME)) {
            sideControllerSignatures.remove(controller)
            return
        }
        if (isCcVolumeController(controller)) return
        val expanded = runCatching { Reflect.getObjectField(controller, "mExpanded") }
            .getOrNull() as? Boolean ?: false
        val signature = currentSideSignature(controller)
        if (!force && allowSkip && sideControllerSignatures[controller] == signature) return
        sideControllerSignatures[controller] = signature
        // 侧边二级菜单的**整体面板**背景：清掉系统兜底色后套柔光玻璃（与滑条同样的做法）。
        (call(controller, "getVolumeContentBg") as? View)?.let {
            styleSidePanelBg(it, signature, force)
        }
        glassVolumeColumnsSide(controller, signature, force)
        val ringer = call(controller, "getVolumeRingerModeLayout") as? View
        val needDialog = runCatching { Reflect.getObjectField(controller, "mNeedShowDialog") }
            .getOrNull() as? Boolean ?: true
        glassRinger(
            ringer, expanded, needDialog, HyperLightGlass.Scene.VOLUME, signature, force,
        )
        glassTimerSlider(ringer, HyperLightGlass.Scene.VOLUME, signature, force)
    }

    private fun styleSidePanelBg(view: View, signature: Long, force: Boolean) {
        if (!force && sideVolumeApplied[view] == signature) return
        view.background = null
        applyOnce(view, signature, force) {
            CcGlassApi.applyStyle(it, CcGlassApi.bionics(TOKEN_DEFAULT), HyperLightGlass.Scene.VOLUME)
        }
    }

    /** 对音量控制器的所有音量列（含收起态使用的临时列 `mTempColumn`）套玻璃并清除深色底。 */
    private fun glassVolumeColumnsSide(controller: Any, signature: Long, force: Boolean) {
        val applyColumn: (Any?) -> Unit = { column ->
            if (column != null) styleVolumeColumn(column, HyperLightGlass.Scene.VOLUME, signature, force)
        }
        (call(controller, "getColumns") as? List<*>)?.forEach(applyColumn)
        runCatching { Reflect.getObjectField(controller, "mTempColumn") }.getOrNull()?.let(applyColumn)
    }

    private fun styleVolumeColumn(
        column: Any,
        scene: HyperLightGlass.Scene,
        signature: Long?,
        force: Boolean,
    ) {
        val columnView = columnViewOf(column) ?: return
        if (!force && signature != null && sideVolumeApplied[columnView] == signature) {
            val slider = columnSliderOf(column)
            if (slider == null || sideVolumeApplied[slider] == signature) return
        }
        VolumeColumnGlass.apply(
            columnView,
            styleRoot = { v ->
                applyOnce(v, signature, force) {
                    CcGlassApi.apply(it, VolumeColumnGlass.COLUMN_TOKEN, scene)
                }
            },
            styleSlider = { v ->
                applyOnce(v, signature, force) {
                    CcGlassApi.applyStyle(it, CcGlassApi.bionics(TOKEN_DEFAULT), scene)
                }
            },
        )
    }

    private fun reapplyOwnedColumn(column: Any) {
        val controller = controllerForColumn(column) ?: return
        if (isCcVolumeController(controller)) {
            if (CcGlassKeys.isEnabled(CcGlassKeys.CC_VOLUME)) {
                styleVolumeColumn(column, HyperLightGlass.Scene.DEFAULT, signature = null, force = true)
            }
        } else if (CcGlassKeys.isEnabled(CcGlassKeys.SIDE_VOLUME)) {
            styleVolumeColumn(column, HyperLightGlass.Scene.VOLUME, currentSideSignature(controller), force = true)
        }
    }

    /** 静音 / 勿扰圆按钮：清除禁用时的深色底并套玻璃。系统重写材质后再次清除并重套。 */
    private fun hookRingerButtons(pluginCl: ClassLoader) {
        val cls = Reflect.findClassIfExists(RINGER_HELPER_CLASS, pluginCl) ?: return
        val methods = cls.declaredMethods.filter {
            (it.name == "applyButtonState" && it.parameterCount == 0) ||
                (it.name == "applyAdvancedMaterialForced" && it.parameterCount == 0) ||
                (it.name == "onExpanded" && it.parameterCount == 2)
        }
        if (methods.isEmpty()) {
            HookHelper.log("$tag: RingerButtonHelper material methods not found")
            return
        }
        methods.forEach { method ->
            method.isAccessible = true
            runCatching {
                HookHelper.hookAfter(method) { param ->
                    val helper = param.thisObject ?: return@hookAfter
                    val layout = runCatching { Reflect.getObjectField(helper, "this\$0") }
                        .getOrNull() ?: return@hookAfter
                    val side = runCatching { Reflect.getObjectField(layout, "mNeedShowDialog") as? Boolean }
                        .getOrNull() ?: return@hookAfter
                    if (!CcGlassKeys.isEnabled(if (side) CcGlassKeys.SIDE_VOLUME else CcGlassKeys.CC_VOLUME)) {
                        return@hookAfter
                    }
                    val expanded = runCatching { Reflect.getObjectField(helper, "mExpanded") as? Boolean }
                        .getOrNull()
                        ?: if (method.name == "onExpanded") param.args.getOrNull(0) as? Boolean ?: false else false
                    val standard = runCatching {
                        Reflect.getObjectField(helper, "mStandardView") as? View
                    }.getOrNull()
                    if (standard != null && !standard.isSelected && standard.background != null) {
                        standard.background = null
                    }
                    val root = layout as? View ?: return@hookAfter
                    glassRinger(
                        root,
                        expanded,
                        needDialog = side,
                        scene = if (side) HyperLightGlass.Scene.VOLUME else HyperLightGlass.Scene.DEFAULT,
                        signature = null,
                        force = true,
                    )
                }
            }.onFailure { HookHelper.log("$tag: hook RingerButtonHelper.${method.name} failed", it) }
        }
    }

    /** 定时滑块：官方在绑定 / 展开 / 材质切换时重写背景，写入后恢复模块玻璃。 */
    private fun hookTimerItems(pluginCl: ClassLoader) {
        val cls = Reflect.findClassIfExists(TIMER_ITEM_CLASS, pluginCl) ?: return
        cls.declaredMethods.filter { it.name == "updateTimerSeekbar" }.forEach { method ->
            method.isAccessible = true
            runCatching {
                HookHelper.hookAfter(method) { param ->
                    val item = param.thisObject ?: return@hookAfter
                    val timer = runCatching {
                        Reflect.getObjectField(item, "mTimer") as? View
                    }.getOrNull() ?: return@hookAfter
                    val needDialog = runCatching {
                        Reflect.getObjectField(item, "mNeedShowDialog") as? Boolean
                    }.getOrNull() ?: true
                    val scene = if (needDialog) {
                        HyperLightGlass.Scene.VOLUME
                    } else {
                        HyperLightGlass.Scene.DEFAULT
                    }
                    val pref = if (needDialog) {
                        CcGlassKeys.SIDE_VOLUME
                    } else {
                        CcGlassKeys.CC_VOLUME
                    }
                    if (!CcGlassKeys.isEnabled(pref)) return@hookAfter
                    applyTimerStyle(timer, scene, signature = null, force = true)
                }
            }.onFailure { HookHelper.log("$tag: hook TimerItem.${method.name} failed", it) }
        }
    }

    private fun applyTimerStyle(
        view: View,
        scene: HyperLightGlass.Scene,
        signature: Long?,
        force: Boolean,
    ) {
        if (!force && signature != null && sideVolumeApplied[view] == signature) return
        if (view.background != null) view.background = null
        glass(view, scene, signature, force)
    }

    private fun glassRinger(
        root: View?,
        expanded: Boolean,
        needDialog: Boolean,
        scene: HyperLightGlass.Scene,
        signature: Long? = null,
        force: Boolean = false,
    ) {
        val view = root ?: return
        val resources = ringerResources ?: return
        traverse(view) { child ->
            if (idName(child) != "bg_blur") return@traverse
            if (!force && signature != null && sideVolumeApplied[child] == signature) return@traverse
            val radius = runCatching {
                Reflect.callStaticMethod(resources, "getButtonRadius", child.context, expanded, needDialog) as? Int
            }.getOrNull() ?: return@traverse
            traverse(child) { inner ->
                if (idName(inner) == "miui_standard_btn" && !inner.isSelected && inner.background != null) {
                    inner.background = null
                }
            }
            if (ringerRadii[child] != radius) {
                ringerRadii[child] = radius
                child.clipToOutline = true
                child.outlineProvider = object : android.view.ViewOutlineProvider() {
                    override fun getOutline(v: View, outline: android.graphics.Outline) {
                        val maxRadius = minOf(v.width, v.height) / 2f
                        outline.setRoundRect(0, 0, v.width, v.height, radius.toFloat().coerceIn(0f, maxRadius))
                    }
                }
            }
            if (child.background != null) child.background = null
            glass(child, scene, signature, force)
        }
    }

    /** 静音 / 勿扰按钮必须是圆形：设置圆形轮廓，否则玻璃会画成方形。 */
    private fun makeCircular(view: View) {
        view.clipToOutline = true
        view.outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(v: View, outline: android.graphics.Outline) {
                outline.setRoundRect(0, 0, v.width, v.height, minOf(v.width, v.height) / 2f)
            }
        }
    }

    /**
     * 融合设备中心：圆形设备组件（每个设备 / 末尾「设备中心」入口）的柔光玻璃。
     *
     * 官方对这些圆形按钮套用的材质是 `ControlCenterMaterialTokens.deviceControlItemToken`，
     * 它的 bionics 分支只有一层纯色（`SolidColorStyle(ic_device_center_item_bionic_bg_color)`），
     * 因此开启「柔光玻璃」后这些按钮仍是实心圆、没有描边玻璃。
     *
     * 处理方式：在官方 `DeviceViewHolder#updateMaterialStyle` 之后，改为套用官方融合设备中心
     * 卡片同款材质 token（`deviceItemToken`，含柔光玻璃与一级磁贴色板）。
     * 与播放器页设备卡片一致：直接拼底层 SDF 玻璃在首次展示时会发灰 / 过糊，走官方 token
     * 才会一次成型。该方法在绑定、配置变化、材质模式变化时都会被调用，覆盖所有重绘时机。
     */
    private fun hookDeviceCenterGlass(pluginCl: ClassLoader) {
        DEVICE_HOLDER_CLASSES.forEach { className ->
            val cls = Reflect.findClassIfExists(className, pluginCl) ?: return@forEach
            val method = cls.declaredMethods.firstOrNull {
                it.name == "updateMaterialStyle" && it.parameterCount == 1
            } ?: return@forEach
            method.isAccessible = true
            runCatching {
                HookHelper.hookAfter(method) { param ->
                    if (!CcGlassKeys.isEnabled(CcGlassKeys.DEVICE_CENTER)) return@hookAfter
                    val container = deviceContainer(param.thisObject) ?: return@hookAfter
                    applyBeforeGlassDraw(container, CcGlassKeys.DEVICE_CENTER) {
                        styleDeviceItemGlass(container)
                    }                }
            }.onFailure { HookHelper.log("$tag: hook $className#updateMaterialStyle failed", it) }
        }
    }

    /** 从 `DeviceViewHolder` 取圆形按钮视图（`binding.container`）。 */
    private fun deviceContainer(holder: Any?): View? {
        val viewHolder = holder ?: return null
        val binding = runCatching { Reflect.getObjectField(viewHolder, "binding") }.getOrNull() ?: return null
        return runCatching { Reflect.getObjectField(binding, "container") as? View }.getOrNull()
    }

    /** Apply after layout and before drawing, when the target and its host are ready. */
    private fun applyBeforeGlassDraw(
        view: View,
        scene: String,
        apply: () -> Boolean,
    ) = applyBeforeGlassDraw(view, { scene }, apply = apply)

    private fun applyBeforeGlassDraw(
        view: View,
        scene: () -> String,
        ready: () -> Boolean = { true },
        applyOnLayout: Boolean = true,
        apply: () -> Boolean,
    ) {
        if (pendingGlassDraws.put(view, true) == true) return
        val listener = object : ViewTreeObserver.OnPreDrawListener,
            View.OnAttachStateChangeListener, View.OnLayoutChangeListener {
            private var observer: ViewTreeObserver? = null
            private var attempts = 0
            private var retryScheduled = false
            private var removed = false

            override fun onViewAttachedToWindow(v: View) {
                observer = v.viewTreeObserver.also { it.addOnPreDrawListener(this) }
                if (applyOnLayout) applyIfReady()
            }

            override fun onViewDetachedFromWindow(v: View) = remove()

            override fun onLayoutChange(
                v: View,
                left: Int, top: Int, right: Int, bottom: Int,
                oldLeft: Int, oldTop: Int, oldRight: Int, oldBottom: Int,
            ) = applyIfReady(fromLayout = true)

            private fun remove() {
                if (removed) return
                removed = true
                observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(this)
                view.removeOnAttachStateChangeListener(this)
                if (applyOnLayout) view.removeOnLayoutChangeListener(this)
                pendingGlassDraws.remove(view)
            }

            private fun scheduleRetry() {
                if (retryScheduled || removed) return
                retryScheduled = true
                view.postDelayed({
                    retryScheduled = false
                    if (!removed && view.isAttachedToWindow) applyIfReady() else remove()
                }, GLASS_RETRY_DELAY_MS)
            }

            private fun applyIfReady(fromLayout: Boolean = false) {
                if (removed) return
                if (!view.isAttachedToWindow || view.width <= 0 || view.height <= 0) return
                if (!fromLayout && (!view.isLaidOut || view.isLayoutRequested)) return
                val key = scene()
                if (!CcGlassKeys.isEnabled(key)) {
                    remove()
                    return
                }
                if (!ready()) {
                    attempts++
                    if (attempts >= MAX_GLASS_RETRIES) remove() else scheduleRetry()
                    return
                }
                attempts++
                val applied = runCatching(apply).getOrElse {
                    HookHelper.log("$tag: initialize $key glass failed", it)
                    false
                }
                if (applied) {
                    remove()
                    return
                }
                if (attempts >= MAX_GLASS_RETRIES) {
                    remove()
                    return
                }
                scheduleRetry()
            }

            override fun onPreDraw(): Boolean {
                applyIfReady()
                return true
            }
        }
        if (applyOnLayout) view.addOnLayoutChangeListener(listener)
        view.addOnAttachStateChangeListener(listener)
        if (view.isAttachedToWindow) listener.onViewAttachedToWindow(view)
    }

    private fun styleDeviceItemGlass(container: View): Boolean {
        if (outlined[container] != true) {
            outlined[container] = true
            makeCircular(container)
        }
        if (container.background != null) container.background = null
        CcGlassApi.setSdfSize(container)
        return CcGlassApi.apply(container, TOKEN_DEVICE_ITEM)
    }

    // ---------------- 「更多设置」按钮 ----------------

    /** 点击时系统会重新套用实心 token，导致玻璃消失；这里在状态变化后重套默认玻璃。 */
    private fun hookMoreButton(pluginCl: ClassLoader) {
        val cls = Reflect.findClassIfExists(MORE_BUTTON_CLASS, pluginCl) ?: return
        val method = cls.declaredMethods.firstOrNull {
            it.name == "dispatchSetPressed" && it.parameterCount == 1
        } ?: return
        method.isAccessible = true
        runCatching {
            HookHelper.hookAfter(method) { param ->
                if (!CcGlassKeys.isEnabled(CcGlassKeys.NETWORK)) return@hookAfter
                (param.thisObject as? View)?.let { CcGlassApi.apply(it, TOKEN_GLASS) }
            }
        }.onFailure { HookHelper.log("$tag: hook more button failed", it) }
    }

    /** 详情页重新绑定材质时系统会写回原生 token，这里在写入完成后恢复当前详情页更多按钮的玻璃。 */
    private fun hookDetailResources(pluginCl: ClassLoader) {
        val cls = Reflect.findClassIfExists(DETAIL_PANEL_DELEGATE_CLASS, pluginCl) ?: return
        val method = Reflect.findMethodIfExists(cls, "updateResources", java.lang.Boolean.TYPE) ?: return
        HookHelper.deoptimize(method)
        runCatching {
            HookHelper.hookAfter(method) { param ->
                if (!CcGlassKeys.isEnabled(CcGlassKeys.NETWORK)) return@hookAfter
                val delegate = param.thisObject ?: return@hookAfter
                val button = runCatching {
                    if (Reflect.getObjectField(delegate, "detailAdapter") == null) return@runCatching null
                    val binding = Reflect.getObjectField(delegate, "binding") ?: return@runCatching null
                    Reflect.getObjectField(binding, "moreButton") as? View
                }.getOrNull() ?: return@hookAfter
                CcGlassApi.apply(button, TOKEN_GLASS)
            }
        }.onFailure { HookHelper.log("$tag: hook detail resources failed", it) }
    }

    // ---------------- 工具 ----------------

    private fun call(target: Any, getter: String, vararg args: Any?): Any? =
        runCatching { Reflect.callMethod(target, getter, *args) }.getOrNull()

    private fun glass(
        view: View,
        scene: HyperLightGlass.Scene = HyperLightGlass.Scene.DEFAULT,
        signature: Long? = null,
        force: Boolean = false,
    ): Boolean = applyOnce(view, signature, force) { CcGlassApi.apply(it, TOKEN_GLASS, scene) }

    /**
     * 仅在状态签名变化时执行 [apply]；[signature] 为 null 表示不缓存（低频路径）。
     * 只有套用成功才记录，避免失败后永久跳过；强制重套失败时清掉旧缓存，留待下次重试。
     */
    private fun applyOnce(
        view: View,
        signature: Long?,
        force: Boolean = false,
        apply: (View) -> Boolean,
    ): Boolean {
        if (!force && signature != null && sideVolumeApplied[view] == signature) return false
        val applied = apply(view)
        if (applied) {
            if (signature != null) sideVolumeApplied[view] = signature
        } else if (force) {
            sideVolumeApplied.remove(view)
        }
        return applied
    }

    private fun byId(root: View?, ids: Set<String>) {
        val view = root ?: return
        traverse(view) { child -> if (idName(child) in ids) glass(child) }
    }

    private fun glassTimerSlider(
        root: View?,
        scene: HyperLightGlass.Scene,
        signature: Long? = null,
        force: Boolean = false,
    ) {
        val view = root ?: return
        traverse(view) { child ->
            if (child.javaClass.simpleName == TIMER_SEEK_BAR_NAME) {
                applyTimerStyle(child, scene, signature, force)
            }
        }
    }

    private fun traverse(view: View, action: (View) -> Unit) {
        action(view)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) traverse(view.getChildAt(i), action)
        }
    }

    private fun forEachChild(parent: ViewGroup, action: (View) -> Unit) {
        for (i in 0 until parent.childCount) action(parent.getChildAt(i))
    }

    private fun findList(root: View?): View? {
        val view = root ?: return null
        var result: View? = null
        traverse(view) { child ->
            if (result == null && child.javaClass.name.contains("RecyclerView")) result = child
        }
        return result
    }

    private fun master(): Boolean = HookPrefs.getBoolean(CcGlassKeys.MASTER, false)

    private fun idName(view: View): String {
        if (view.id == View.NO_ID) return ""
        idNameCache[view]?.let { return it }
        val name = runCatching { view.resources.getResourceEntryName(view.id) }.getOrDefault("")
        idNameCache[view] = name
        return name
    }

    companion object {
        private const val MEDIA_CONTENT_CLASS = "com.android.systemui.QSControlMiPlayDetailContent"
        private const val MEDIA_HEADER_CLASS = "com.android.systemui.QSControlMiPlayDetailHeader"
        private const val NOTIFICATION_MEDIA_HOST_CLASS =
            "com.android.systemui.statusbar.notification.modal.ModalQSControlDetail"
        private val MEDIA_VOLUME_TRACK_OUTLINE = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) {
                val track = ((view as? SeekBar)?.progressDrawable as? LayerDrawable)
                    ?.findDrawableByLayerId(android.R.id.background) ?: return
                val bounds = track.bounds
                if (bounds.isEmpty) return
                outline.setRoundRect(
                    bounds.left + view.paddingLeft, bounds.top + view.paddingTop,
                    bounds.right + view.paddingLeft, bounds.bottom + view.paddingTop,
                    bounds.height() / 2f,
                )
            }
        }
        const val KEY = "cc_glass"

        private const val TOKEN_GLASS = "DefaultContentBgMaterialToken"
        private const val TOKEN_DEFAULT = "DEFAULT_GLASS_TOKEN"
        private const val TOKEN_ACTIVATED = "ACTIVATED_GLASS_TOKEN"

        /** 融合设备中心卡片同款材质（含柔光玻璃）；圆形设备组件复用它。 */
        private const val TOKEN_DEVICE_ITEM = "DeviceItemToken"

        private const val SECONDARY_BASE =
            "miui.systemui.controlcenter.panel.secondary.SecondaryPanelControllerBase"
        private const val TILE_ICON_CLASS =
            "miui.systemui.controlcenter.qs.tileview.QSTileItemIconView"
        private const val TIMER_SEEK_BAR_NAME = "MiuiVolumeTimerSeekBar"
        private const val DETAIL_ADAPTER_CLASS = "com.android.systemui.qs.QSDetailContent\$Adapter"
        private const val RINGER_HELPER_CLASS =
            "com.android.systemui.miui.volume.MiuiRingerModeLayout\$RingerButtonHelper"
        private const val MORE_BUTTON_CLASS =
            "miui.systemui.controlcenter.widget.DetailPanelMoreButtonView"
        private const val DETAIL_PANEL_DELEGATE_CLASS =
            "miui.systemui.controlcenter.panel.secondary.detail.DetailPanelDelegate"
        private const val SIDE_VOLUME_CONTROLLER =
            "com.android.systemui.miui.volume.VolumePanelViewController"
        private const val VOLUME_DIALOG_MOTION =
            "com.android.systemui.miui.volume.MiuiVolumeDialogMotion"
        private const val VOLUME_COLUMN_CLASS =
            "com.android.systemui.miui.volume.VolumeColumn"
        private const val TIMER_ITEM_CLASS =
            "com.android.systemui.miui.volume.TimerItem"
        private const val CC_VOLUME_DELEGATE =
            "miui.systemui.controlcenter.panel.secondary.volume.VolumePanelDelegate"
        private const val CC_VOLUME_ANIMATOR =
            "miui.systemui.controlcenter.panel.secondary.volume.VolumePanelAnimator"
        private const val RINGER_RES_CLASS =
            "com.android.systemui.miui.volume.RingerButtonRes"

        private const val MAX_GLASS_RETRIES = 40
        private const val GLASS_RETRY_DELAY_MS = 32L

        /** 融合设备中心的圆形组件：每个设备 + 末尾「融合设备中心」入口。 */
        private val DEVICE_HOLDER_CLASSES = listOf(
            "miui.systemui.controlcenter.panel.main.devicecenter.devices.DeviceItemViewHolder",
            "miui.systemui.controlcenter.panel.main.devicecenter.devices.DetailViewHolder",
        )

        private val SLIDER_IDS = setOf("bionics_progress_bg", "progress_bg")
        private val SIDE_VOLUME_METHODS = setOf(
            "showVolumePanelH", "initPanelView", "reInit", "updateExpandedH",
            "updateVolumeColumnSliderH", "updateColumnH", "updateTempColumnH",
            "bindExpandedColumns", "bindCollapsedColumns", "setAppVolumeColumns",
            "updatePaging", "initColumn", "onMaterialModeChanged", "onAppVolumePrefetchReady",
            "updateVolumePanelSize", "showH", "setControlCenterPanel", "updateSuperVolumeView",
        )
        private val SIDE_STRUCTURAL_METHODS =
            setOf("showVolumePanelH", "initPanelView", "reInit", "onMaterialModeChanged")
        private val SIDE_HOT_METHODS = setOf(
            "updateVolumeColumnSliderH", "updateSuperVolumeView", "updateColumnH", "updateTempColumnH",
        )
        private val CC_VVC_REFRESH_METHODS = setOf(
            "initPanelView", "updateExpandedH", "onMaterialModeChanged",
            "bindExpandedColumns", "bindCollapsedColumns", "setAppVolumeColumns", "updatePaging",
        )
    }
}

package cn.ianzb.hyperrefine.hook.systemui

import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.TextView
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.ref.WeakReference
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.util.Collections
import java.util.HashSet
import java.util.WeakHashMap
import java.util.concurrent.ConcurrentHashMap

/**
 * 侧边音量条（按音量键呼出）百分比数值显示。
 *
 * 目标：`com.android.systemui.miui.volume.VolumePanelViewController` / `VolumeColumn`（插件内）
 * - `updateVolumeColumnSliderH` / `updateSuperVolumeView` 等控制器刷新之后写入百分比文本并维护可见性
 * - 新版官方多应用音量列（`AppVolumeSeekBarListener` / `updateAppVolumeData`）不会走流状态刷新，
 *   由监听器与列数据更新回调按列定位控制器，再合并到下一帧刷新
 * - 打开、初始化及切换展开状态时刷新，拖动期间每帧最多刷新一次
 *
 * 位置开关（`side_volume_inside`）：
 * - 关闭：收起态在音量区域上方悬浮显示（`miui_super_volume_collapsed`）；
 * - 开启：改为音量条内部上方显示（`miui_super_volume_expanded`）。
 *
 */
class SideVolumePercentHook : BaseHook() {

    override val key: String = KEY
    private val pendingUpdates = java.util.WeakHashMap<View, Boolean>()
    private val columnControllers = WeakHashMap<Any, WeakReference<Any>>()
    private val activeControllers: MutableSet<Any> =
        Collections.newSetFromMap(WeakHashMap<Any, Boolean>())
    private val hookedFrameClasses: MutableSet<Class<*>> =
        Collections.synchronizedSet(HashSet())
    private val columnBindings = WeakHashMap<Any, ColumnBinding>()
    private val animatorFieldsCache = ConcurrentHashMap<Class<*>, AnimatorFields>()
    private var getColumnViewMethod: Method? = null
    private var getColumnSuperVolumeMethod: Method? = null
    private var getColumnIconMethod: Method? = null
    private var getColumnIconColorResMethod: Method? = null
    private var getColumnSsMethod: Method? = null
    private var getColumnSliderMethod: Method? = null

    private class ColumnBinding(view: View, text: TextView, icon: View?) {
        private val viewRef = WeakReference(view)
        private val textRef = WeakReference(text)
        private var iconRef = icon?.let(::WeakReference)

        fun view(): View? = viewRef.get()
        fun text(): TextView? = textRef.get()
        fun icon(): View? = iconRef?.get()
        fun updateIcon(value: View?) {
            iconRef = value?.let(::WeakReference)
        }
        fun isAlive(): Boolean = viewRef.get() != null && textRef.get() != null
    }
    private class AnimatorFields(val expanded: Field?, val columns: Field?)

    override fun init() {
        val systemCl = target.classLoader ?: return
        PluginLoader.register(key, systemCl) { pluginCl ->
            val controller = Reflect.findClassIfExists(CONTROLLER_CLASS, pluginCl)
            if (controller == null) {
                HookHelper.log("$tag: $CONTROLLER_CLASS not found")
                return@register
            }
            HookHelper.log("$tag: $CONTROLLER_CLASS found (plugin CL)")
            runCatching {
                controller.declaredMethods
                    .filter { it.name in UPDATE_METHODS }
                    .forEach { method ->
                        method.isAccessible = true
                        HookHelper.hookAfter(method) { param ->
                            val thiz = param.thisObject ?: return@hookAfter
                            remember(thiz, rescan = method.name !in HOT_UPDATE_METHODS)
                            if (method.name == "initColumn") {
                                param.args.firstOrNull()?.let { column ->
                                    registerColumn(column, thiz)
                                    synchronized(columnBindings) { columnBindings.remove(column) }
                                }
                            }
                            scheduleUpdate(thiz)
                        }
                    }
            }.onFailure { HookHelper.log("$tag: hook failed", it) }

            runCatching {
                val columnClass = Reflect.findClassIfExists(COLUMN_CLASS, pluginCl) ?: return@runCatching
                getColumnViewMethod = zeroArgMethod(columnClass, "getView")
                getColumnSuperVolumeMethod = zeroArgMethod(columnClass, "getSuperVolume")
                getColumnIconMethod = zeroArgMethod(columnClass, "getIcon")
                getColumnIconColorResMethod = zeroArgMethod(columnClass, "getIconColorRes")
                getColumnSsMethod = zeroArgMethod(columnClass, "getSs")
                getColumnSliderMethod = zeroArgMethod(columnClass, "getSlider")
                columnClass.declaredMethods
                    .filter {
                        (it.name == "updateAppVolumeData" && it.parameterCount == 0) ||
                            (it.name == "fillAppVolumeInfo" && it.parameterCount == 1)
                    }
                    .forEach { method ->
                        method.isAccessible = true
                        HookHelper.hookAfter(method) { param ->
                            param.thisObject?.let { scheduleForColumn(it) }
                        }
                    }
            }.onFailure { HookHelper.log("$tag: hook column failed", it) }

            runCatching {
                val listenerClass = Reflect.findClassIfExists(LISTENER_CLASS, pluginCl) ?: return@runCatching
                listenerClass.declaredMethods
                    .filter {
                        it.name == "onProgressChanged" ||
                            it.name == "onStartTrackingTouch" ||
                            it.name == "onStopTrackingTouch"
                    }
                    .forEach { method ->
                        method.isAccessible = true
                        HookHelper.hookAfter(method) { param ->
                            val listener = param.thisObject ?: return@hookAfter
                            val column = runCatching { Reflect.getObjectField(listener, "column") }.getOrNull()
                                ?: return@hookAfter
                            if (param.args.getOrNull(0) is SeekBar) scheduleForColumn(column)
                        }
                    }
            }.onFailure { HookHelper.log("$tag: hook listener failed", it) }

            hookExpandAnimator(pluginCl)
        }
    }

    /**
     * 二级面板展开时 `VolumeExpandCollapsedAnimator` 会抑制布局，只逐帧手写各列根视图 / 滑条 /
     * 图标边界，不再布局列内的 `superVolume`。新建的官方多应用音量列因此整个展开动画期间
     * 百分比文本都没有尺寸、保持 GONE，动画结束后才随正常布局出现。
     *
     * 这里在动画逐帧回调之后按当前列高度手动测量 / 摆放文本并复用统一位置算法，使其与其他列
     * 一起从第一帧起就出现并跟随高度变化；动画结束后再在正常布局完成时重新对齐一次。
     */
    private fun hookExpandAnimator(pluginCl: ClassLoader) {
        val cls = Reflect.findClassIfExists(EXPAND_ANIMATOR_CLASS, pluginCl)
        if (cls == null) {
            HookHelper.log("$tag: $EXPAND_ANIMATOR_CLASS not found")
            return
        }
        runCatching {
            cls.declaredMethods
                .filter { it.name == "initView" && it.parameterCount == 5 }
                .forEach { method ->
                    method.isAccessible = true
                    HookHelper.hookAfter(method) { param ->
                        param.thisObject?.let { hookExpandFrameCallback(it) }
                    }
                }
        }.onFailure { HookHelper.log("$tag: hook expand initView failed", it) }

        runCatching {
            val complete = cls.declaredMethods.firstOrNull {
                it.name == "onAnimComplete" && it.parameterCount == 1
            } ?: return@runCatching
            complete.isAccessible = true
            HookHelper.hookAfter(complete) { param ->
                val animator = param.thisObject ?: return@hookAfter
                if (HookPrefs.getBoolean(KEY, false)) scheduleExpandResync(animator)
            }
        }.onFailure { HookHelper.log("$tag: hook expand complete failed", it) }
    }

    private fun hookExpandFrameCallback(animator: Any) {
        runCatching {
            val field = animator.javaClass.declaredFields.firstOrNull { field ->
                field.name == "frameCallback" ||
                    field.type.name == "android.view.Choreographer\$FrameCallback"
            } ?: return@runCatching
            field.isAccessible = true
            val callback = field.get(animator) ?: return@runCatching
            val callbackClass = callback.javaClass
            if (hookedFrameClasses.contains(callbackClass)) return@runCatching
            val ownerField = callbackClass.declaredFields.firstOrNull { candidate ->
                runCatching {
                    candidate.isAccessible = true
                    candidate.get(callback) === animator
                }.getOrDefault(false)
            } ?: callbackClass.declaredFields.firstOrNull { candidate ->
                candidate.type.isInstance(animator).also {
                    if (it) runCatching { candidate.isAccessible = true }
                }
            } ?: return@runCatching
            val doFrame = callbackClass.declaredMethods.firstOrNull {
                it.name == "doFrame" && it.parameterCount == 1 &&
                    it.parameterTypes[0] == java.lang.Long.TYPE
            } ?: return@runCatching
            doFrame.isAccessible = true
            if (!hookedFrameClasses.add(callbackClass)) return@runCatching
            runCatching {
                HookHelper.hookAfter(doFrame) { param ->
                    if (!HookPrefs.getBoolean(KEY, false)) return@hookAfter
                    val lambda = param.thisObject ?: return@hookAfter
                    val owner = runCatching { ownerField.get(lambda) }.getOrNull() ?: return@hookAfter
                    followExpandAnimation(owner)
                }
            }.onFailure {
                hookedFrameClasses.remove(callbackClass)
                HookHelper.log("$tag: hook expand doFrame failed", it)
            }
        }.onFailure { HookHelper.log("$tag: hook expand frame callback failed", it) }
    }

    private fun followExpandAnimation(animator: Any) {
        runCatching {
            if (isExpanded(animator) != true) return
            for (item in columnsOf(animator)) {
                val column = item ?: continue
                val binding = bindingOf(column) ?: continue
                val text = showColumnPercent(column, binding) ?: continue
                val view = binding.view() ?: continue
                layoutColumnText(view, text)
                PercentText.applyVerticalPosition(text, PREF)
            }
        }.onFailure { HookHelper.log("$tag: followExpandAnimation failed", it) }
    }

    private fun isExpanded(animator: Any): Boolean? {
        val field = animatorFields(animator.javaClass).expanded
            ?: return runCatching { Reflect.getObjectField(animator, "mExpanded") }.getOrNull() as? Boolean
        return runCatching { field.get(animator) }.getOrNull() as? Boolean
    }

    private fun animatorFields(type: Class<*>): AnimatorFields =
        animatorFieldsCache.getOrPut(type) {
            AnimatorFields(fieldInHierarchy(type, "mExpanded"), fieldInHierarchy(type, "volumeColumnList"))
        }

    private fun zeroArgMethod(type: Class<*>, name: String): Method? {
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

    private fun fieldInHierarchy(type: Class<*>, name: String): Field? {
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

    private fun readColumn(method: Method?, column: Any, name: String): Any? =
        if (method != null) runCatching { method.invoke(column) }.getOrNull()
        else runCatching { Reflect.callMethod(column, name) }.getOrNull()

    private fun bindingOf(column: Any): ColumnBinding? {
        val cached = synchronized(columnBindings) { columnBindings[column] }
        if (cached != null && cached.isAlive()) return cached
        if (cached != null) {
            synchronized(columnBindings) {
                if (columnBindings[column] === cached) columnBindings.remove(column)
            }
        }
        val view = readColumn(getColumnViewMethod, column, "getView") as? View ?: return null
        val text = readColumn(getColumnSuperVolumeMethod, column, "getSuperVolume") as? TextView ?: return null
        val icon = readColumn(getColumnIconMethod, column, "getIcon") as? View
        val binding = ColumnBinding(view, text, icon)
        synchronized(columnBindings) { columnBindings[column] = binding }
        return binding
    }

    private fun layoutColumnText(columnView: View, text: TextView) {
        val parentWidth = columnView.width
        val parentHeight = columnView.height
        if (parentWidth <= 0 || parentHeight <= 0) return
        // 列根的边界由动画逐帧写入，子文本不走布局；文本内容 / 字号变化时重新量一次即可。
        if (text.isLayoutRequested || text.measuredWidth <= 0 || text.measuredHeight <= 0) {
            val spec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
            text.measure(spec, spec)
        }
        val width = text.measuredWidth
        val height = text.measuredHeight
        if (width <= 0 || height <= 0) return
        // 与官方列布局一致：顶部居中 + layout_marginTop，避免贴底摆放留下超大位移补偿。
        val topMargin = (text.layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin ?: 0
        val left = ((parentWidth - width) / 2).coerceAtLeast(0)
        val top = topMargin.coerceAtMost((parentHeight - height).coerceAtLeast(0))
        if (text.left != left || text.top != top || text.width != width || text.height != height) {
            text.layout(left, top, left + width, top + height)
        }
    }

    private fun scheduleExpandResync(animator: Any) {
        val root = runCatching { Reflect.getObjectField(animator, "mVolumeView") }.getOrNull() as? View
            ?: return
        root.post { resyncAfterExpand(animator, root, 0) }
    }

    private fun resyncAfterExpand(animator: Any, root: View, attempt: Int) {
        if (!HookPrefs.getBoolean(KEY, false)) return
        if (isExpanded(animator) != true) return
        runCatching {
            for (item in columnsOf(animator)) {
                val column = item ?: continue
                val binding = bindingOf(column) ?: continue
                if (showColumnPercent(column, binding) != null) {
                    binding.text()?.let { PercentText.applyVerticalPosition(it, PREF) }
                }
            }
        }.onFailure { HookHelper.log("$tag: resyncAfterExpand failed", it) }
        if (attempt < EXPAND_RESYNC_ATTEMPTS) {
            root.postOnAnimation { resyncAfterExpand(animator, root, attempt + 1) }
        }
    }

    private fun columnsOf(animator: Any): List<*> {
        val field = animatorFields(animator.javaClass).columns
        val value = if (field != null) runCatching { field.get(animator) }.getOrNull()
        else runCatching { Reflect.getObjectField(animator, "volumeColumnList") }.getOrNull()
        return (value as? List<*>).orEmpty()
    }

    private fun showColumnPercent(column: Any, binding: ColumnBinding): TextView? {
        val view = binding.view() ?: return null
        val text = binding.text() ?: return null
        if (view.visibility != View.VISIBLE) {
            text.setVisible(false)
            return null
        }
        val (value, max) = valueOf(column) ?: return null
        val icon = binding.icon() ?: (readColumn(getColumnIconMethod, column, "getIcon") as? View)
            ?.also { binding.updateIcon(it) }
        val iconColorRes = readColumn(getColumnIconColorResMethod, column, "getIconColorRes") as? Int
        PercentText.show(text, value, max, PREF, icon, iconColorRes, HIGHLIGHT_COLOR)
        return text
    }

    private fun remember(controller: Any, rescan: Boolean = true) {
        val added = synchronized(activeControllers) { activeControllers.add(controller) }
        if (!added && !rescan) return
        (runCatching { Reflect.getObjectField(controller, "mColumns") }.getOrNull() as? List<*>)
            ?.forEach { column -> if (column != null) registerColumn(column, controller) }
        runCatching { Reflect.getObjectField(controller, "mTempColumn") }.getOrNull()
            ?.let { registerColumn(it, controller) }
    }

    private fun registerColumn(column: Any, controller: Any) {
        synchronized(columnControllers) {
            if (columnControllers[column]?.get() === controller) return
            columnControllers[column] = WeakReference(controller)
        }
    }

    private fun controllerFor(column: Any): Any? {
        val cached = synchronized(columnControllers) { columnControllers[column]?.get() }
        if (cached != null) return cached
        val existing = synchronized(activeControllers) { activeControllers.toList() }
        return existing.firstOrNull { controller ->
            val columns = runCatching { Reflect.getObjectField(controller, "mColumns") }.getOrNull() as? List<*>
            val temp = runCatching { Reflect.getObjectField(controller, "mTempColumn") }.getOrNull()
            columns?.any { it === column } == true || temp === column
        }?.also { registerColumn(column, it) }
    }

    private fun scheduleForColumn(column: Any) {
        val mapped = controllerFor(column)
        if (mapped != null) {
            scheduleUpdate(mapped)
            return
        }
        val controllers = synchronized(activeControllers) { activeControllers.toList() }
        controllers.forEach { scheduleUpdate(it) }
    }

    private fun scheduleUpdate(controller: Any) {
        if (!HookPrefs.getBoolean(KEY, false)) return
        val view = runCatching { Reflect.getObjectField(controller, "mVolumeView") }.getOrNull() as? View ?: return
        if (pendingUpdates.put(view, true) == true) return
        // 原生拖动可在同一帧触发两个回调，合并后再读取最终状态。
        view.postOnAnimation {
            pendingUpdates.remove(view)
            if (view.isAttachedToWindow && HookPrefs.getBoolean(KEY, false)) update(controller)
        }
    }

    private fun update(controller: Any) {
        runCatching {
            val expanded = runCatching { Reflect.getObjectField(controller, "mExpanded") }.getOrNull() as? Boolean ?: false
            val inside = HookPrefs.getBoolean(INSIDE_KEY, false)
            if (lastInside != inside) {
                lastInside = inside
                HookHelper.log("$tag: inside=$inside, expanded=$expanded")
            }

            val columns = (Reflect.getObjectField(controller, "mColumns") as? List<*>).orEmpty()
            val temp = if (expanded) null else Reflect.getObjectField(controller, "mTempColumn")

            val showColumn = expanded || inside
            fun updateColumn(c: Any) {
                val binding = bindingOf(c) ?: return
                val view = binding.view() ?: return
                val text = binding.text() ?: return
                if (!showColumn || view.visibility != View.VISIBLE) {
                    text.setVisible(false)
                    return
                }
                val shown = showColumnPercent(c, binding) ?: return
                PercentText.applyVerticalPosition(shown, PREF)
            }
            columns.forEach { if (it != null) updateColumn(it) }
            if (temp != null && columns.none { it === temp }) updateColumn(temp)

            // 悬浮文本（`miui_super_volume_collapsed`）：收起态且未开启「条内显示」时显示（仅当前激活流）。
            val panelText = runCatching { Reflect.getObjectField(controller, "mSuperVolume") }.getOrNull() as? TextView
            val panelBg = runCatching { Reflect.getObjectField(controller, "mSuperVolumeBg") }.getOrNull() as? View
            val pair = if (!inside && !expanded) {
                val tempVisible = Reflect.getObjectField(controller, "mShouldTempBeVisible") == true &&
                    temp != null &&
                    (readColumn(getColumnViewMethod, temp, "getView") as? View)?.visibility == View.VISIBLE
                val active = if (tempVisible) temp else Reflect.callMethod(controller, "getActiveColumn")
                active?.let(::valueOf)
            } else null
            panelBg?.setVisible(pair != null)
            if (panelText != null) {
                if (pair != null) {
                    PercentText.show(
                        panelText, pair.first, pair.second, PREF, null, null, HIGHLIGHT_COLOR,
                        lowVolumeColor = 0xFF344054.toInt(),
                    )
                    PercentText.applyVerticalPosition(panelText, PREF)
                } else {
                    panelText.setVisible(false)
                }
            }
        }.onFailure { HookHelper.log("$tag: update failed", it) }
    }

    /**
     * 取某音量栏的当前数值。优先取真实音量等级（`ss.level` / `ss.levelMax`，随音量实时更新、不会停在动画中间），
     * 其次取滑条当前进度（官方多应用音量列 slider 满值为 100）。
     */
    private fun valueOf(column: Any): Pair<Int, Int>? {
        PercentText.levelOf(readColumn(getColumnSsMethod, column, "getSs"))?.let { return it }
        return PercentText.progressOf(readColumn(getColumnSliderMethod, column, "getSlider"))
    }

    private fun View.setVisible(visible: Boolean) {
        val target = if (visible) View.VISIBLE else View.GONE
        if (visibility != target) visibility = target
    }

    companion object {
        const val KEY = "side_volume_percent"
        const val PREF = "side_volume"
        const val INSIDE_KEY = "side_volume_inside"
        const val CONTROLLER_CLASS = "com.android.systemui.miui.volume.VolumePanelViewController"
        const val COLUMN_CLASS = "com.android.systemui.miui.volume.VolumeColumn"
        const val LISTENER_CLASS = "com.android.systemui.miui.volume.AppVolumeSeekBarListener"
        const val EXPAND_ANIMATOR_CLASS = "com.android.systemui.miui.volume.VolumeExpandCollapsedAnimator"
        private const val EXPAND_RESYNC_ATTEMPTS = 3

        /** 兜底高值喇叭图标蓝色。 */
        val HIGHLIGHT_COLOR: Int = 0xFF3482FF.toInt()
        private val UPDATE_METHODS = setOf(
            "updateVolumeColumnSliderH", "updateSuperVolumeView", "showVolumePanelH", "initPanelView",
            "updateExpandedH", "updateColumnH", "updateTempColumnH", "updateVolumePanelSize",
            "bindExpandedColumns", "bindCollapsedColumns", "initColumn", "setAppVolumeColumns",
            "onMaterialModeChanged", "onAppVolumePrefetchReady", "updatePaging", "showH",
        )
        private val HOT_UPDATE_METHODS = setOf(
            "updateVolumeColumnSliderH", "updateSuperVolumeView", "updateColumnH", "updateTempColumnH",
        )

        private var lastInside: Boolean? = null
    }
}

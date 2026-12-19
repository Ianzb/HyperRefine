package cn.ianzb.hyperrefine.hook.systemui

import android.graphics.Color
import android.graphics.Typeface
import android.util.TypedValue
import android.view.View
import android.view.ViewGroup
import android.widget.SeekBar
import android.widget.TextView
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 百分比数值文本的格式化与样式应用（字号 / 字重 / 字体颜色）。
 *
 * 字体颜色规则：
 * - 关闭「跟随图标」：固定灰色（[GRAY_COLOR]，即图标低值 / 静音时的灰色）；
 * - 开启「跟随图标」：优先取图标当前颜色（如侧边音量条的颜色资源），取不到时按进度判断——
 *   低于 [HIGHLIGHT_RATIO] 用灰色，否则用图标高值彩色（`highlightColor`）。
 */
object PercentText {

    private const val DEFAULT_SIZE = 13f

    /**
     * 图标低值 / 静音时的灰色。
     *
     * 与控制中心播放器组件「暂无播放」文案完全一致（插件
     * `color/media_player_empty_state_text_color` = `#80ffffff`，即 50% 不透明度的白）。
     */
    private const val GRAY_COLOR = 0x80FFFFFF.toInt()

    /** 图标由灰变彩的进度阈值（插件为 `0.12f`）。 */
    private const val HIGHLIGHT_RATIO = 0.12f

    /** 按字重缓存 Typeface，避免高频回调里反复 `Typeface.create`。 */
    private val typefaceCache = ConcurrentHashMap<Int, Typeface>()

    private data class TextStyle(val size: Float, val weight: Int, val followIcon: Boolean)
    private val styleCache = ConcurrentHashMap<String, TextStyle>()
    private val positionCache = ConcurrentHashMap<String, Float>()
    private val cacheLock = Any()
    @Volatile private var cacheListenerRegistered = false

    private fun ensureCacheListener() {
        if (cacheListenerRegistered) return
        synchronized(cacheLock) {
            if (cacheListenerRegistered) return
            cacheListenerRegistered = true
            HookPrefs.registerListener {
                styleCache.clear()
                positionCache.clear()
            }
        }
    }

    private fun styleFor(pref: String): TextStyle {
        ensureCacheListener()
        styleCache[pref]?.let { return it }
        val style = TextStyle(
            size = HookPrefs.getFloat("${pref}_font_size", DEFAULT_SIZE).coerceIn(4f, 48f),
            weight = weightFor(pref),
            followIcon = HookPrefs.getBoolean("${pref}_follow_icon", true),
        )
        styleCache[pref] = style
        return style
    }

    private fun positionFor(pref: String): Float {
        ensureCacheListener()
        positionCache[pref]?.let { return it }
        val position = HookPrefs.getFloat("${pref}_position", 90f)
        positionCache[pref] = position
        return position
    }

    /** 垂直位置重试计数（布局未就绪时逐帧重试，带上限）。 */
    private val verticalRetry = java.util.WeakHashMap<TextView, Int>()
    private val pendingVerticalRetry = java.util.Collections.newSetFromMap(java.util.WeakHashMap<TextView, Boolean>())

    /** 已安装布局同步监听的文本及其父容器，布局变化后按最新尺寸与 top 重算 translationY。 */
    private class LayoutSync(var pref: String) {
        var parentRef: java.lang.ref.WeakReference<View>? = null
        var parentListener: View.OnLayoutChangeListener? = null
    }
    private val layoutSyncs = java.util.WeakHashMap<TextView, LayoutSync>()

    /**
     * 文本从窗口分离时移除父容器监听，避免父容器（及其视图树）被监听回调或缓存长期持有；
     * 重新附着后恢复监听并重新对齐。
     */
    private val attachStateListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            val text = v as? TextView ?: return
            val state = layoutSyncs[text] ?: return
            val parent = text.parent as? View
            if (parent != null && state.parentListener == null) {
                attachParentListener(state, text, parent)
            }
            applyVerticalPosition(text, state.pref)
        }

        override fun onViewDetachedFromWindow(v: View) {
            val text = v as? TextView ?: return
            val state = layoutSyncs[text] ?: return
            state.parentRef?.get()?.let { parent ->
                state.parentListener?.let(parent::removeOnLayoutChangeListener)
            }
            state.parentRef = null
            state.parentListener = null
        }
    }

    /** StreamState 的 level / levelMax 字段缓存，避免逐帧通过反射门面查找。 */
    private class StreamFields(val level: java.lang.reflect.Field, val levelMax: java.lang.reflect.Field)
    private val streamFieldsCache = ConcurrentHashMap<Class<*>, StreamFields>()

    /** 垂直位置最大重试帧数。 */
    private const val MAX_VERTICAL_RETRIES = 30

    fun percentText(value: Int, max: Int): String {
        if (max <= 0) return "0%"
        val percent = (value.toFloat() * 100f / max).roundToInt()
        return "$percent%"
    }

    /** 从 SliderViewHolder 之类的宿主取 `top_text` 文本视图。 */
    fun findTopText(holder: Any?): TextView? {
        if (holder == null) return null
        runCatching { Reflect.callMethod(holder, "getTopText") }.getOrNull()
            ?.let { if (it is TextView) return it }
        val item = runCatching { Reflect.getObjectField(holder, "itemView") }.getOrNull() as? View
            ?: return null
        return findViewByName(item, "top_text")
    }

    fun findViewByName(root: View, name: String): TextView? {
        if (root is TextView && entryName(root) == name) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findViewByName(root.getChildAt(i), name)?.let { return it }
            }
        }
        return null
    }

    /** 取视图 id 的资源名（避免使用已弃用的 `Resources.getIdentifier`）。 */
    private fun entryName(view: View): String? =
        runCatching { view.resources.getResourceEntryName(view.id) }.getOrNull()

    /** SeekBar 的当前值与最大值。 */
    fun progressOf(slider: Any?): Pair<Int, Int>? {
        val bar = slider as? SeekBar ?: return null
        val max = bar.max
        if (max <= 0) return null
        return bar.progress to max
    }

    /** StreamState 的 level / levelMax（侧边音量条兜底）。 */
    fun levelOf(streamState: Any?): Pair<Int, Int>? {
        if (streamState == null) return null
        val fields = streamFieldsOf(streamState.javaClass) ?: return null
        val level = runCatching { fields.level.get(streamState) }.getOrNull() as? Int ?: return null
        val levelMax = runCatching { fields.levelMax.get(streamState) }.getOrNull() as? Int ?: return null
        if (levelMax <= 0) return null
        return level to levelMax
    }

    private fun streamFieldsOf(type: Class<*>): StreamFields? {
        streamFieldsCache[type]?.let { return it }
        val level = fieldInHierarchy(type, "level") ?: return null
        val levelMax = fieldInHierarchy(type, "levelMax") ?: return null
        return StreamFields(level, levelMax).also { streamFieldsCache[type] = it }
    }

    private fun fieldInHierarchy(type: Class<*>, name: String): java.lang.reflect.Field? {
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

    /**
     * 写入百分比文本并应用样式。
     *
     * @param pref 样式配置键前缀（如 `cc_volume`），读取 `*_font_size` / `*_font_weight` / `*_follow_icon`
     * @param icon 图标视图（用于解析颜色资源 id）
     * @param iconColorRes 图标颜色（颜色资源 id 或字面量，可空）；提供时以它为准
     * @param highlightColor 图标高值（彩色）颜色；无法获知图标颜色时按进度使用
     */
    fun show(
        tv: TextView,
        value: Int,
        max: Int,
        pref: String,
        icon: View?,
        iconColorRes: Int? = null,
        highlightColor: Int,
        lowVolumeColor: Int? = null,
    ) {
        val text = percentText(value, max)
        if (!android.text.TextUtils.equals(tv.text, text)) tv.text = text
        if (tv.visibility != View.VISIBLE) tv.visibility = View.VISIBLE

        val style = styleFor(pref)
        val size = style.size
        val expectedPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, size, tv.resources.displayMetrics)
        // 与视图当前值比较后再写入，避免拖动逐帧触发 measure/layout。
        if (abs(tv.textSize - expectedPx) > 0.5f) tv.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size)
        val typeface = typefaceFor(style.weight)
        if (tv.typeface !== typeface) tv.typeface = typeface

        // The floating side-volume pill is light for nonzero levels below the icon's color threshold.
        val color = lowVolumeColor?.takeIf { value > 0 && max > 0 && value.toFloat() / max < HIGHLIGHT_RATIO }
            ?: textColor(value, max, icon, iconColorRes, highlightColor, style.followIcon)
        if (tv.currentTextColor != color) tv.setTextColor(color)
    }

    /**
     * 按配置的上下位置百分比在同级容器内平移百分比文本。
     *
     * - `100%`：保持原位（顶部）；
     * - `0%`：移动到容器底部。
     *
     * @param pref 样式配置键前缀（读取 `${pref}_position`，0–100）
     */
    fun applyVerticalPosition(tv: TextView, pref: String) {
        ensureLayoutSync(tv, pref)
        val percent = positionFor(pref)
        val parent = tv.parent as? View
        if (parent == null || parent.height <= 0 || tv.height <= 0) {
            // 首次打开时视图尚未布局（高度为 0），等下一帧布局完成后再套用，
            // 否则要等用户改动数值触发下一次回调才会移动。
            scheduleVerticalRetry(tv, pref)
            return
        }
        // 以「文本占满父容器整个高度」为基准做平移：100% 紧贴上边缘、0% 紧贴下边缘，
        // 减去 tv.top 以消掉文本自身布局带来的顶部内边距（否则上端会始终留一段边距）。
        val available = parent.height - tv.height
        if (available < 0) {
            scheduleVerticalRetry(tv, pref)
            return
        }
        verticalRetry.remove(tv)
        val ty = (1f - percent.coerceIn(0f, 100f) / 100f) * available - tv.top
        if (abs(tv.translationY - ty) > 0.5f) tv.translationY = ty
    }

    /**
     * 安装一次性的布局监听：父容器高度或文本布局位置变化后重新计算 `translationY`。
     * 展开音量条后直接关闭再重新打开时，父容器会从展开尺寸变回一级尺寸并重新布局文本，
     * 若不重算会残留展开状态下的位移补偿，把百分比顶到音量条上方。
     */
    private fun ensureLayoutSync(tv: TextView, pref: String) {
        val parent = tv.parent as? View
        val existing = layoutSyncs[tv]
        if (existing != null) {
            existing.pref = pref
            val boundParent = existing.parentRef?.get()
            if (boundParent === parent) {
                if (parent != null && existing.parentListener == null) {
                    attachParentListener(existing, tv, parent)
                }
                return
            }
            boundParent?.let { old -> existing.parentListener?.let(old::removeOnLayoutChangeListener) }
            existing.parentRef = null
            existing.parentListener = null
            if (parent != null) attachParentListener(existing, tv, parent)
            return
        }
        val state = LayoutSync(pref)
        tv.addOnAttachStateChangeListener(attachStateListener)
        tv.addOnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val text = v as? TextView ?: return@addOnLayoutChangeListener
            layoutSyncs[text]?.let { applyVerticalPosition(text, it.pref) }
        }
        if (parent != null) attachParentListener(state, tv, parent)
        layoutSyncs[tv] = state
    }

    private fun attachParentListener(state: LayoutSync, tv: TextView, parent: View) {
        val ref = java.lang.ref.WeakReference(tv)
        val listener = View.OnLayoutChangeListener { v, _, _, _, _, _, _, _, _ ->
            val text = ref.get() ?: return@OnLayoutChangeListener
            if (text.parent !== v) return@OnLayoutChangeListener
            layoutSyncs[text]?.let { applyVerticalPosition(text, it.pref) }
        }
        parent.addOnLayoutChangeListener(listener)
        state.parentRef = java.lang.ref.WeakReference(parent)
        state.parentListener = listener
    }

    /** 布局未就绪时重试（带上限，避免视图长期不可见时无限循环）。 */
    private fun scheduleVerticalRetry(tv: TextView, pref: String) {
        val attempts = verticalRetry[tv] ?: 0
        if (attempts >= MAX_VERTICAL_RETRIES || !pendingVerticalRetry.add(tv)) return
        verticalRetry[tv] = attempts + 1
        tv.postOnAnimation {
            pendingVerticalRetry.remove(tv)
            if (tv.isAttachedToWindow) applyVerticalPosition(tv, pref) else verticalRetry.remove(tv)
        }
    }

    /** 计算文本颜色：关闭跟随固定灰色；开启跟随图标（低值灰色 / 高值彩色）。 */
    private fun textColor(
        value: Int,
        max: Int,
        icon: View?,
        iconColorRes: Int?,
        highlightColor: Int,
        followIcon: Boolean,
    ): Int {
        if (!followIcon) return GRAY_COLOR
        resolveIconColor(icon, iconColorRes)?.let { return it }
        val ratio = if (max > 0) value.toFloat() / max else 0f
        return if (ratio < HIGHLIGHT_RATIO) GRAY_COLOR else highlightColor
    }

    /**
     * 解析图标颜色：`iconColorRes` 为颜色资源 id 时解析为颜色，为字面量时直接使用；取不到返回 null。
     */
    private fun resolveIconColor(icon: View?, iconColorRes: Int?): Int? {
        if (icon == null || iconColorRes == null || iconColorRes == 0) return null
        val color = runCatching { icon.resources.getColor(iconColorRes, icon.context.theme) }.getOrNull()
            ?: iconColorRes
        return color.takeIf { Color.alpha(it) != 0 }
    }

    /**
     * 读取字重；新版本存 100–900 的整数，旧版本存预设名称。
     *
     * 先按字符串读，兼容尚未迁移的旧值；若存储类型已是整数 / Float，
     * `getString` 会返回默认值 null，再退回 `getIntFlexible`。
     */
    private fun weightFor(pref: String): Int {
        val key = "${pref}_font_weight"
        // `HookPrefs.getString` 在类型不匹配时会返回默认值而不是抛异常；若默认值传
        // "400"，已写入的整数 / Float 字重就会被永远读成 400。这里默认 null，只有
        // 真正存了字符串（旧版预设名）才走 `weightOf`，否则按数值读取。
        val raw = HookPrefs.getString(key, null)
        return if (raw != null) {
            weightOf(raw)
        } else {
            HookPrefs.getIntFlexible(key, 400).coerceIn(100, 900)
        }
    }

    fun weightOf(weight: String?): Int =
        weight?.toIntOrNull()?.coerceIn(100, 900) ?: when (weight) {
            "light" -> 300
            "medium" -> 500
            "semibold" -> 600
            "bold" -> 700
            "black" -> 900
            else -> 400
        }

    private fun typefaceFor(weight: Int): Typeface =
        typefaceCache.getOrPut(weight) { Typeface.create(Typeface.DEFAULT, weight, false) }
}

package cn.ianzb.hyperrefine.hook.systemui.glass

import android.view.View
import android.view.ViewGroup
import java.lang.ref.WeakReference

/**
 * 官方竖向音量列（`VolumeColumn`）的玻璃 / 深色兜底处理。
 *
 * 官方侧边音量条（[CcGlassHook]）与模块自绘的多应用音量面板（`OfficialVolumeColumnFactory`）
 * 使用的都是官方 `VolumeColumn`，这里抽出一套**完全一致**的处理，避免两处参数漂移：
 * 1. 列根套材质 token（`DefaultContentBgMaterialToken`）；
 * 2. 隐藏官方玻璃列新增的底图层（`volume_column_slider_bg_glass` / `volume_column_slider_bg_blend`），
 *    清除各层深色实心兜底背景（`volume_column_view`）；
 * 3. 对滑条 `volume_column_slider` 清背景并套 SDF 玻璃（`DEFAULT_GLASS_TOKEN`）。
 *
 * 侧边音量条路径需要按状态签名缓存（高频 `updateVolumeColumnSliderH`），因此把套用动作以
 * [styleRoot] / [styleSlider] 回调注入，缓存由调用方决定。
 */
object VolumeColumnGlass {

    /** 列根材质 token（与侧边音量列一致）。 */
    const val COLUMN_TOKEN = "DefaultContentBgMaterialToken"

    /** 滑条底层 SDF 玻璃 token（与侧边音量列一致）。 */
    const val SLIDER_TOKEN = "DEFAULT_GLASS_TOKEN"

    private const val ID_VIEW = "volume_column_view"
    private const val ID_SLIDER_BG_GLASS = "volume_column_slider_bg_glass"
    private const val ID_SLIDER_BG_BLEND = "volume_column_slider_bg_blend"
    private const val ID_SLIDER = "volume_column_slider"

    private class ColumnNodes(
        val selfIsNativeLayer: Boolean,
        val selfIsViewLayer: Boolean,
        val selfIsSlider: Boolean,
        val nativeLayers: List<WeakReference<View>>,
        val viewLayers: List<WeakReference<View>>,
        val sliders: List<WeakReference<View>>,
        val structure: ColumnStructureSnapshot<View>,
    ) {
        fun nativeViews(): List<View> = nativeLayers.mapNotNull { it.get() }
        fun viewLayerViews(): List<View> = viewLayers.mapNotNull { it.get() }
        fun sliderViews(): List<View> = sliders.mapNotNull { it.get() }
    }

    /** 列内目标图层缓存：展开动画逐帧清理时避免重复遍历整棵树与解析资源 id 名。 */
    private val nodeCache = WeakNodeCache<View, ColumnNodes>(
        isContainer = { it is ViewGroup },
        childCountOf = { (it as? ViewGroup)?.childCount ?: 0 },
        childAt = { view, index -> (view as? ViewGroup)?.getChildAt(index) },
    )

    /**
     * 对一根音量列套玻璃。
     *
     * @param styleRoot 列根材质套用（侧边音量条路径带状态缓存）。
     * @param styleSlider 滑条 SDF 玻璃套用（侧边音量条路径带状态缓存）。
     */
    fun apply(columnView: View, styleRoot: (View) -> Unit, styleSlider: (View) -> Unit) {
        styleRoot(columnView)
        val nodes = nodesOf(columnView)
        if (nodes.selfIsNativeLayer) hideNativeLayer(columnView)
        if (nodes.selfIsViewLayer) columnView.background = null
        if (nodes.selfIsSlider) {
            columnView.background = null
            styleSlider(columnView)
        }
        nodes.nativeViews().forEach { hideNativeLayer(it) }
        nodes.viewLayerViews().forEach { it.background = null }
        nodes.sliderViews().forEach { v ->
            v.background = null
            styleSlider(v)
        }
    }

    /**
     * 只清理官方写在列上的玻璃 / 混色底图层，供控制中心展开动画逐帧回调后调用。
     * 官方动画每帧都会改写这两个图层的 alpha 与轮廓，若不清理会盖在模块玻璃上形成浅色块。
     */
    fun clearNativeLayers(columnView: View, clearMaterial: Boolean = true) {
        val nodes = nodesOf(columnView)
        if (nodes.selfIsNativeLayer) hideNativeLayer(columnView, clearMaterial)
        if (nodes.selfIsViewLayer) columnView.background = null
        nodes.nativeViews().forEach { hideNativeLayer(it, clearMaterial) }
        nodes.viewLayerViews().forEach { it.background = null }
    }

    private fun hideNativeLayer(v: View, clearMaterial: Boolean = true) {
        if (v.background != null) v.background = null
        if (v.alpha != 0f) v.alpha = 0f
        if (clearMaterial) CcGlassApi.clearMaterial(v)
    }

    private fun nodesOf(columnView: View): ColumnNodes {
        nodeCache.get(columnView) { it.structure }?.let { return it }
        var selfView = false
        var selfNative = false
        var selfSlider = false
        val native = ArrayList<View>(2)
        val views = ArrayList<View>(1)
        val sliders = ArrayList<View>(1)
        fun classify(v: View, isRoot: Boolean) {
            when (idName(v)) {
                ID_SLIDER_BG_GLASS, ID_SLIDER_BG_BLEND ->
                    if (isRoot) selfNative = true else native.add(v)
                ID_VIEW -> if (isRoot) selfView = true else views.add(v)
                ID_SLIDER -> if (isRoot) selfSlider = true else sliders.add(v)
            }
        }
        fun visit(v: View) {
            classify(v, false)
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) visit(v.getChildAt(i))
            }
        }
        val structure = nodeCache.snapshot(columnView)
        classify(columnView, true)
        if (columnView is ViewGroup) {
            for (i in 0 until columnView.childCount) visit(columnView.getChildAt(i))
        }
        val nodes = ColumnNodes(
            selfNative,
            selfView,
            selfSlider,
            native.map { WeakReference(it) },
            views.map { WeakReference(it) },
            sliders.map { WeakReference(it) },
            structure,
        )
        nodeCache.put(columnView, nodes)
        return nodes
    }

    private fun idName(v: View): String? =
        runCatching { v.resources.getResourceEntryName(v.id) }.getOrNull()
}

package cn.ianzb.hyperrefine.hook.connect

import android.graphics.Canvas
import android.graphics.drawable.Drawable
import cn.ianzb.hyperrefine.hook.miuix.TopBarGradientHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect

/**
 * 融合设备中心（`CirculateWorldActivity`）的顶栏渐变模糊（目标进程 `com.milink.service:ui`）。
 *
 * 该界面内容由 Fragment / Compose 列表承载，不驱动 MIUIX `ActionBarContainer` 的滚动遮罩，
 * 故**常驻模糊**（[alwaysBlur]）。
 *
 * 另外，小米互联内置 MIUIX 的「自带渐变遮罩」不止在 `ActionBarContainer` 里画：
 * - `ActionBarContainer` 分别绘制主背景和渐变遮罩；
 * - `ActionBarOverlayLayout.dispatchDraw` 另外绘制内容区顶部背景和渐变。
 *
 * 因此这里在启用时把这几处一并抑制，顶栏只剩我们加的模糊。
 */
class CirculateWorldTopBarGradientHook : TopBarGradientHook() {

    override val alwaysBlur: Boolean = true

    override fun init() {
        super.init()
        val loader = target.classLoader ?: return
        val overlay = Reflect.findClassIfExists(OVERLAY_LAYOUT, loader) ?: return
        for (layout in listOf(
            MaskLayout("q", "p1", listOf("O", "R")),
            MaskLayout("P", "X5", listOf("J", "K", "M")),
        )) {
            if (suppressOverlayContentMask(overlay, layout)) {
                suppressBarContainerMask(loader, layout.painters)
                HookHelper.log("$tag: top bar mask fields ${layout.header}/${layout.alpha}")
                return
            }
        }
        HookHelper.log("$tag: top bar mask layout unavailable")
    }

    private class MaskLayout(val header: String, val alpha: String, val painters: List<String>)

    private fun suppressBarContainerMask(loader: ClassLoader, painters: List<String>) {
        val barClass = Reflect.findClassIfExists(BAR, loader) ?: return
        for (name in painters) {
            val method = Reflect.findMethodIfExists(barClass, name, Canvas::class.java) ?: continue
            HookHelper.intercept(method) { chain ->
                if (enabled()) null else chain.proceed()
            }
        }
    }

    /** 抑制 `ActionBarOverlayLayout` 顶部那层自带渐变 / content-header 背景。 */
    private fun suppressOverlayContentMask(overlayClass: Class<*>, layout: MaskLayout): Boolean {
        val dispatchDraw = Reflect.findMethodIfExists(overlayClass, "dispatchDraw", Canvas::class.java)
            ?: return false
        val headerField = runCatching { Reflect.findField(overlayClass, layout.header) }.getOrNull()
            ?.takeIf { it.type == Drawable::class.java } ?: return false
        val gradientAlphaField = runCatching { Reflect.findField(overlayClass, layout.alpha) }.getOrNull()
            ?.takeIf { it.type == Float::class.javaPrimitiveType } ?: return false

        HookHelper.intercept(dispatchDraw) { chain ->
            if (!enabled()) {
                chain.proceed()
            } else {
                val target = chain.thisObject
                val savedHeader = runCatching { headerField.get(target) }.getOrNull()
                val savedAlpha = runCatching { gradientAlphaField.getFloat(target) }.getOrDefault(0f)
                try {
                    headerField.set(target, null)
                    gradientAlphaField.setFloat(target, 0f)
                    chain.proceed()
                } finally {
                    runCatching { headerField.set(target, savedHeader) }
                    runCatching { gradientAlphaField.setFloat(target, savedAlpha) }
                }
            }
        }
        return true
    }

    private companion object {
        const val BAR = "miuix.appcompat.internal.app.widget.ActionBarContainer"
        const val OVERLAY_LAYOUT = "miuix.appcompat.internal.app.widget.ActionBarOverlayLayout"

    }
}

package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import android.graphics.Color

/**
 * 原生电池图标的着色决策（纯函数，便于 JVM 测试）。
 *
 * 与 HyperOS `MiuiBatteryMeterView.updateLightDarkTint` 同源：
 * `useTint` 时取 `DarkIconDispatcher.getTint` 的区域 tint；
 * 否则取 `DarkIconDispatcherExt.getDarkIntensity` 的区域明暗强度。
 * 区域未命中时原生返回 `-1` / `0f`，这里映射为白色（浅色状态栏图标）。
 */
object CapsuleTint {

    const val NATIVE_NO_TINT = -1

    fun resolve(
        useTint: Boolean,
        inDarkArea: Boolean,
        darkIntensity: Float,
        tintColor: Int,
        lightColor: Int,
        darkColor: Int,
    ): Int {
        val raw = if (useTint) {
            if (inDarkArea) tintColor else NATIVE_NO_TINT
        } else {
            if (inDarkArea && darkIntensity > 0f) darkColor else lightColor
        }
        return if (raw == NATIVE_NO_TINT || raw == 0 || (raw ushr 24) == 0) {
            Color.WHITE
        } else {
            raw
        }
    }

    /**
     * `DarkIconDispatcher.isInArea` 的等价判定：
     * 只要求矩形覆盖视图宽度的过半部分且贴近屏幕顶部，不检查垂直位置。
     */
    fun isInArea(
        viewX: Int,
        viewWidth: Int,
        areaLeft: Int,
        areaRight: Int,
        areaTop: Int,
    ): Boolean {
        if (viewWidth <= 0) return false
        val overlap = maxOf(0, minOf(viewX + viewWidth, areaRight) - maxOf(viewX, areaLeft))
        return overlap * 2 > viewWidth && areaTop <= 0
    }
}

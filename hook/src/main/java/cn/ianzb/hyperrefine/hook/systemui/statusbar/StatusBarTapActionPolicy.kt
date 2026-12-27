/*
 * Adapted from XiaomiHelper (https://github.com/HowieHChen/XiaomiHelper)
 * Copyright (C) 2026 HowieHChen
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE. See the
 * GNU General Public License for more details.
 *
 * You should have received a copy of the GNU General Public License
 * along with this program. If not, see <https://www.gnu.org/licenses/>.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar

enum class TapDecision { PROCEED, SWALLOW, HANDLE }

/** 状态栏空白区域单击 / 双击自定义动作的纯策略（不依赖任何 Android API）。 */
object StatusBarTapActionPolicy {

    const val DEBOUNCE_MS = 600L

    private const val MASK_A = 0x800000
    private const val MASK_B = 0x100000
    private const val MASK_C = 0x20000

    /** 双击优先取双击配置，其余走单击配置；未知或缺失值视为默认行为。 */
    fun resolveAction(isDoubleTap: Boolean, single: String?, double: String?): String {
        val raw = if (isDoubleTap) double else single
        return if (raw != null && raw in StatusBarExtraKeys.ACTION_VALUES) {
            raw
        } else {
            StatusBarExtraKeys.ACTION_DEFAULT
        }
    }

    /** 系统禁用掩码需三个位同时命中才拦截点击，部分位不阻断。 */
    fun isDisabledMask(state: Int?): Boolean =
        state != null &&
            (state and MASK_A != 0) &&
            (state and MASK_B != 0) &&
            (state and MASK_C != 0)

    /** 距上次接管不足 600ms 时防抖拦截；恰好 600ms 放行，时钟回退视为放行。 */
    fun isDebounced(lastMs: Long?, nowMs: Long): Boolean {
        if (lastMs == null) return false
        if (nowMs < lastMs) return false
        return nowMs - lastMs < DEBOUNCE_MS
    }

    /**
     * 决策顺序：默认 / 未知动作或状态流不可用 -> 放行原生；
     * 系统禁用掩码命中 -> 吞掉点击不执行动作；防抖命中 -> 吞掉点击不刷新时间；
     * 其余 -> 接管（含 disabled，由调用方记录点击时间后执行器空操作）。
     */
    fun decide(
        action: String,
        disableState: Int?,
        flowAvailable: Boolean,
        lastClickMs: Long?,
        nowMs: Long,
    ): TapDecision {
        if (action !in StatusBarExtraKeys.ACTION_VALUES || action == StatusBarExtraKeys.ACTION_DEFAULT) {
            return TapDecision.PROCEED
        }
        if (!flowAvailable) return TapDecision.PROCEED
        if (isDisabledMask(disableState)) return TapDecision.SWALLOW
        if (isDebounced(lastClickMs, nowMs)) return TapDecision.SWALLOW
        return TapDecision.HANDLE
    }
}

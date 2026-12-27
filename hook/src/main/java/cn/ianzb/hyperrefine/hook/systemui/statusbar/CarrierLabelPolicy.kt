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

/**
 * 锁屏 / 控制中心运营商名称隐藏与 HD 标识隐藏的纯策略，不依赖任何 Android / 目标类。
 */
internal object CarrierLabelPolicy {

    /** 运营商文本当前所属位置；未知时按控制中心处理。 */
    enum class CarrierPosition { UNKNOWN, KEYGUARD, CONTROL_CENTER }

    /**
     * 按 Carrier 视图自身的 `isKeyguardLayout` 标记解析位置：
     * 锁屏布局为 KEYGUARD，其余（控制中心或未知）统一按控制中心处理。
     */
    fun resolvePosition(isKeyguardLayout: Boolean): CarrierPosition =
        if (isKeyguardLayout) CarrierPosition.KEYGUARD else CarrierPosition.CONTROL_CENTER

    /**
     * 判断某个运营商视图是否应按实时开关清空文本。
     *
     * - KEYGUARD 只检查锁屏 SIM1 / SIM2；CONTROL_CENTER 与 UNKNOWN 只检查控制中心 SIM1 / SIM2；
     * - viewId 为 0、未解析（sim id 为 0）或不匹配任一 SIM 视图 id 时一律不清空。
     */
    fun shouldClearText(
        position: CarrierPosition,
        viewId: Int,
        sim1Id: Int,
        sim2Id: Int,
        lockscreenSim1: Boolean,
        lockscreenSim2: Boolean,
        ccSim1: Boolean,
        ccSim2: Boolean,
    ): Boolean {
        if (viewId == 0) return false
        val isSim1 = sim1Id != 0 && sim1Id == viewId
        val isSim2 = sim2Id != 0 && sim2Id == viewId
        if (!isSim1 && !isSim2) return false
        return when (position) {
            CarrierPosition.KEYGUARD -> if (isSim1) lockscreenSim1 else lockscreenSim2
            CarrierPosition.CONTROL_CENTER, CarrierPosition.UNKNOWN -> if (isSim1) ccSim1 else ccSim2
        }
    }

    /**
     * `updateHDText` 参数改写：开关开启且至少两个参数时把 HD / plus 两个参数都置为 false；
     * 其它情况返回 null，保持原参数与行为。
     */
    fun resolveHdArgs(enabled: Boolean, args: List<Any?>): Pair<Boolean, Boolean>? =
        if (enabled && args.size >= 2) false to false else null
}

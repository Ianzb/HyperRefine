/*
 * Adapted from CapsuleBar (https://github.com/MOUAJMD/CapsuleBar), commit 126828eb62ae2d790998d7edfafb99d06b9943c6.
 * Copyright (c) 2026 MOUAJMD, MIT License (see LICENSES/MIT-CapsuleBar.txt).
 * Modified for HyperRefine: pure Kotlin math extracted from CapsuleState / CircularStatusView for JVM tests.
 */
package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

/** 与 Android 框架无关的胶囊数值规则。 */
object CapsuleBarMath {

    /**
     * 综合 SignalStrength.getLevel() 与各制式 CellSignalStrength 的 level / dBm 计算 0..4 格。
     * [cellLevels] 与 [cellDbms] 按下标一一对应。
     * [miuiLevel] 为 MIUI/HyperOS 的 0..4 格系统显示等级（SignalStrength.getMiuiLevel()）；
     * 有效时优先采用以与系统状态栏信号格一致，缺失或越界时回退到 AOSP / dBm 规则。
     */
    fun extractSignalLevel(
        bestLevel: Int,
        cellLevels: IntArray,
        cellDbms: IntArray,
        miuiLevel: Int? = null,
    ): Int {
        if (miuiLevel != null && miuiLevel in 0..4) return miuiLevel
        var best = bestLevel
        for (i in cellLevels.indices) {
            val level = cellLevels[i]
            if (level > best) best = level
            val dbm = cellDbms.getOrElse(i) { 0 }
            if (dbm < 0 && dbm > -140 && best <= 1) {
                when {
                    dbm >= -95 -> if (best < 4) best = 4
                    dbm >= -105 -> if (best < 3) best = 3
                    dbm >= -115 -> if (best < 2) best = 2
                }
            }
        }
        return best.coerceIn(0, 4)
    }

    /** 与 Android TelephonyDisplayInfo / TelephonyManager 常量对应的网络制式文本。 */
    fun isNrDisplay(networkType: Int, overrideNetworkType: Int): Boolean =
        networkType == 20 || overrideNetworkType == 3 || overrideNetworkType == 5

    fun resolveNetGen(networkType: Int, overrideNetworkType: Int, nr: Boolean): String {
        if (nr) return "5G"
        if (networkType == 13 || networkType == 18 ||
            overrideNetworkType == 1 || overrideNetworkType == 2
        ) {
            return "4G"
        }
        return when (networkType) {
            3, 5, 6, 8, 9, 10, 12, 14, 15, 17 -> "3G"
            1, 2, 4, 7, 11, 16 -> "2G"
            else -> "4G"
        }
    }

    /** CapsuleBar `resolveActiveCellularGen` 的纯函数版本。 */
    fun resolveActiveCellularGen(
        dataSlot: Int,
        sim1Level: Int,
        sim2Level: Int,
        sim1NetGen: String,
        sim2NetGen: String,
        sim1Is5G: Boolean,
        sim2Is5G: Boolean,
    ): String {
        fun genForLevel(netGen: String, is5G: Boolean): String =
            netGen.ifEmpty { if (is5G) "5G" else "4G" }

        return when (dataSlot) {
            0 -> genForLevel(sim1NetGen, sim1Is5G)
            1 -> genForLevel(sim2NetGen, sim2Is5G)
            else -> when {
                sim1Level >= 0 -> genForLevel(sim1NetGen, sim1Is5G)
                sim2Level >= 0 -> genForLevel(sim2NetGen, sim2Is5G)
                else -> "4G"
            }
        }
    }

    /** 信号点阵点亮数量；5 点阵按 level/4*5 近似映射（与原作一致）。 */
    fun litDotCount(level: Int, dotCount: Int): Int {
        val clamped = level.coerceIn(0, 4)
        if (dotCount == 5) return (clamped * 5f / 4f + 0.5f).toInt().coerceIn(0, 5)
        return clamped.coerceIn(0, dotCount)
    }

    /** capsule 样式内网络图标与电量文本相对中心的间距。 */
    fun halfDistance(
        baseHalfDist: Float,
        deltaHalf: Float,
        minHalfDist: Float,
        maxHalfDist: Float,
    ): Float {
        val upper = maxOf(minHalfDist, maxHalfDist)
        return (baseHalfDist + deltaHalf).coerceIn(minHalfDist, upper)
    }

    /** capsule 样式内按图标/电量实际宽度、内边距与最小间隙计算对称半间距。 */
    fun capsuleHalfDistance(
        baseHalfDist: Float,
        deltaHalf: Float,
        iconHalfWidth: Float,
        batteryHalfWidth: Float,
        innerHalfSpan: Float,
        edgeMargin: Float,
        minGap: Float,
    ): Float {
        val minHalfDist = (iconHalfWidth + batteryHalfWidth + minGap) * 0.5f
        val maxHalfDist = innerHalfSpan - edgeMargin - maxOf(iconHalfWidth, batteryHalfWidth)
        return halfDistance(baseHalfDist, deltaHalf, minHalfDist, maxHalfDist)
    }

    /** 使字形实际墨迹在 [centerY] 处垂直居中时 drawText 所需的基线。 */
    fun centeredGlyphBaseline(centerY: Float, inkTop: Int, inkBottom: Int): Float =
        centerY - (inkTop + inkBottom) * 0.5f

    /** 胶囊外侧左侧状态栏图标组的水平位移：按声明范围夹紧并叠加渲染偏移后换算为像素（正值向右）。 */
    fun externalIconOffsetPx(offsetDp: Int, density: Float): Float =
        CapsuleBarKeys.effectiveLeftIconOffsetDp(offsetDp) * density

    /**
     * 胶囊水平偏移分配：水平偏移始终移动胶囊自身，正值不推动左侧图标组；
     * 负值把等量左移同步转给左侧图标组，保持两者间距、避免胶囊左移时重叠。
     */
    data class HorizontalOffsetPlan(
        val capsuleTranslationPx: Float,
        val extraLeftIconShiftPx: Float,
    )

    fun planHorizontalOffsets(offsetXdp: Int, opticalInsetPx: Float, density: Float): HorizontalOffsetPlan {
        val requestedPx = CapsuleBarKeys.clampOffsetX(offsetXdp) * density
        return HorizontalOffsetPlan(
            capsuleTranslationPx = requestedPx + opticalInsetPx,
            extraLeftIconShiftPx = if (requestedPx < 0f) -requestedPx else 0f,
        )
    }

    /** 宿主右边界内允许的胶囊最大 translationX（像素）。 */
    fun maxCapsuleTranslationPx(hostWidthPx: Int, capsuleBaseRightPx: Int): Float =
        (hostWidthPx - capsuleBaseRightPx).toFloat()

    /** 胶囊水平位移只钳制右边界，向左偏移不受右侧限制。 */
    fun clampCapsuleTranslationPx(desiredPx: Float, maxRightPx: Float): Float =
        if (maxRightPx.isFinite()) minOf(desiredPx, maxRightPx) else desiredPx

    /** 左侧图标组最终位移：配置偏移减去胶囊左移转嫁量。 */
    fun shiftedExternalIconOffsetPx(
        offsetDp: Int,
        capsuleExtraLeftShiftPx: Float,
        density: Float,
    ): Float = externalIconOffsetPx(offsetDp, density) - capsuleExtraLeftShiftPx
}

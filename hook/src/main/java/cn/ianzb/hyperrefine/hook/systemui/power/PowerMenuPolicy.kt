/*
 * Adapted from HyperChanger (https://github.com/ColdP/HyperChanger)
 * Copyright (C) 2026 btm_m
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License, or (at your option) any later version.
 */
package cn.ianzb.hyperrefine.hook.systemui.power

/** 电源菜单两侧扩展滑条。 */
enum class PowerMenuSlider { LEFT, RIGHT }

/**
 * 电源菜单扩展滑条的纯逻辑（不依赖 Android 运行时，便于单测）。
 *
 * - 左滑条：向上 `recovery`，向下 `bootloader`（界面顶部 `Recovery`、底部 `Fastboot`）。
 * - 右滑条：向上 `fastboot`（Fastbootd），向下 `edl`（EDL）。
 * - 所有可用动作都必须先经过确认浮层，绝不直接重启。
 */
object PowerMenuPolicy {

    val SUPPORTED_REASONS: Set<String> = setOf("recovery", "bootloader", "fastboot", "edl")

    fun isValidReason(reason: String?): Boolean = reason in SUPPORTED_REASONS

    fun reasonFor(slider: PowerMenuSlider, mode: Int): String? = when (slider) {
        PowerMenuSlider.LEFT -> when (mode) {
            0 -> "recovery"
            1 -> "bootloader"
            else -> null
        }
        PowerMenuSlider.RIGHT -> when (mode) {
            0 -> "fastboot"
            1 -> "edl"
            else -> null
        }
    }

    fun requiresConfirmation(reason: String?): Boolean = reason != null

    fun labelFor(slider: PowerMenuSlider, mode: Int): String? = when (slider) {
        PowerMenuSlider.LEFT -> when (mode) {
            0 -> "Recovery"
            1 -> "Fastboot"
            else -> null
        }
        PowerMenuSlider.RIGHT -> when (mode) {
            0 -> "Fastbootd"
            1 -> "EDL"
            else -> null
        }
    }
}

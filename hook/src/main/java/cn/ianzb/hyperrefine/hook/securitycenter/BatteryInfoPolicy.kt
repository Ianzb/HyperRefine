/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.securitycenter

import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

/** 电池健康度 SOH 纯解析与格式化。 */
internal object BatteryHealthPolicy {
    fun parseSoh(value: Any?): Int? {
        val parsed = when (value) {
            is Int -> value
            is Long -> if (value in Int.MIN_VALUE..Int.MAX_VALUE) value.toInt() else return null
            is String -> value.trim().toIntOrNull() ?: return null
            else -> return null
        }
        return parsed.takeIf { it in 1..100 }
    }

    fun ratioSoh(design: Long?, full: Long?): Int? {
        if (design == null || design <= 0L || full == null || full <= 0L) return null
        val rounded = round(full.toDouble() / design.toDouble() * 100.0).toInt()
        return if (rounded > 100) 100 else rounded.takeIf { it >= 1 }
    }

    fun formatSohText(soh: Int?): String? =
        soh?.takeIf { it in 1..100 }?.let { "$it%" }

    fun isSohReportMethod(returnType: Class<*>, paramTypes: Array<Class<*>>): Boolean =
        returnType == Void.TYPE &&
            paramTypes.contentEquals(arrayOf(Int::class.javaPrimitiveType!!))
}

/** SOH 后台兜底读取的重试预算：次数与间隔双重上限，失败后保持宿主原展示。 */
internal object BatteryHealthFallbackPolicy {
    const val MAX_ATTEMPTS = 3
    const val RETRY_INTERVAL_MS = 10_000L

    fun shouldAttempt(
        attempts: Int,
        nowMs: Long,
        lastAttemptAtMs: Long,
        inFlight: Boolean,
        hasCachedSoh: Boolean,
    ): Boolean {
        if (hasCachedSoh || inFlight) return false
        if (attempts >= MAX_ATTEMPTS) return false
        if (attempts > 0 && lastAttemptAtMs > 0L && nowMs - lastAttemptAtMs in 0 until RETRY_INTERVAL_MS) {
            return false
        }
        return true
    }
}

internal data class BatteryRowSpec(
    val key: String,
    val title: String,
    val order: Int,
)

/** 更多电池信息纯格式化、官方行保护与定时满充判定。 */
internal object MoreBatteryInfoPolicy {
    const val OFFICIAL_HEALTH_KEY = "reference_battery_health"
    const val OFFICIAL_CURRENT_TEMP_KEY = "reference_current_temp"
    const val OFFICIAL_TODAY_CHARGE_KEY = "reference_toady_charge_time"
    const val OFFICIAL_CYCLE_KEY = "reference_cycle_count"
    const val OFFICIAL_PRODUCTION_KEY = "reference_production_date"
    const val OFFICIAL_FIRST_USE_KEY = "reference_first_use_date"
    const val OFFICIAL_DESIGN_KEY = "reference_battery_design_capacity"
    const val OFFICIAL_FULL_KEY = "reference_battery_full_capacity"
    const val OFFICIAL_MAX_KEY = "reference_battery_max_capacity"
    const val OFFICIAL_VOLTAGE_KEY = "reference_battery_voltage"
    const val OFFICIAL_TECHNOLOGY_KEY = "reference_battery_technology"
    const val OFFICIAL_STATUS_KEY = "reference_battery_status"
    const val OFFICIAL_CURRENT_KEY = "reference_battery_current_now"
    const val OFFICIAL_CAPACITY_LEVEL_KEY = "reference_battery_capacity_level"
    const val OFFICIAL_TIME_TO_FULL_KEY = "reference_battery_time_to_full"
    const val OFFICIAL_DAYS_TO_FULL_KEY = "reference_days_to_full_charge"

    const val KEY_DESIGN = OFFICIAL_DESIGN_KEY
    const val KEY_FULL = OFFICIAL_FULL_KEY
    const val KEY_MAX_PERCENT = OFFICIAL_MAX_KEY
    const val KEY_VOLTAGE = OFFICIAL_VOLTAGE_KEY
    const val KEY_CURRENT = OFFICIAL_CURRENT_KEY
    const val KEY_STATUS = OFFICIAL_STATUS_KEY
    const val KEY_TECHNOLOGY = OFFICIAL_TECHNOLOGY_KEY
    const val KEY_CAPACITY_LEVEL = OFFICIAL_CAPACITY_LEVEL_KEY
    const val KEY_TIME_TO_FULL = OFFICIAL_TIME_TO_FULL_KEY
    const val KEY_DAYS_TO_FULL = OFFICIAL_DAYS_TO_FULL_KEY

    const val BATTERY_PROTECT_MODE_KEY = "security_pc_secure_protect_mode_key"
    const val BATTERY_LAST_FULLY_CHARGE_TIME_KEY = "pc_security_center_last_fully_charge_time"
    const val PROTECT_MODE_ALWAYS = 2
    const val FULL_CHARGE_CYCLE_MS = 2_592_000_000L
    const val ONE_DAY_MS = 86_400_000L

    private val officialKeepKeys = setOf(
        OFFICIAL_HEALTH_KEY,
        OFFICIAL_CURRENT_TEMP_KEY,
        OFFICIAL_TODAY_CHARGE_KEY,
        OFFICIAL_CYCLE_KEY,
        OFFICIAL_PRODUCTION_KEY,
        OFFICIAL_FIRST_USE_KEY,
        OFFICIAL_DESIGN_KEY,
        OFFICIAL_FULL_KEY,
        OFFICIAL_MAX_KEY,
        OFFICIAL_VOLTAGE_KEY,
        OFFICIAL_TECHNOLOGY_KEY,
        OFFICIAL_STATUS_KEY,
        OFFICIAL_CURRENT_KEY,
        OFFICIAL_CAPACITY_LEVEL_KEY,
        OFFICIAL_TIME_TO_FULL_KEY,
        OFFICIAL_DAYS_TO_FULL_KEY,
    )

    private val dynamicSpecs = listOf(
        BatteryRowSpec(OFFICIAL_DESIGN_KEY, "设计容量", 10),
        BatteryRowSpec(OFFICIAL_FULL_KEY, "当前满充容量", 20),
        BatteryRowSpec(OFFICIAL_MAX_KEY, "最大容量比", 30),
        BatteryRowSpec(OFFICIAL_CYCLE_KEY, "循环次数", 40),
        BatteryRowSpec(OFFICIAL_STATUS_KEY, "充电状态", 50),
        BatteryRowSpec(OFFICIAL_CURRENT_KEY, "当前电流", 60),
        BatteryRowSpec(OFFICIAL_VOLTAGE_KEY, "电池电压", 70),
        BatteryRowSpec(OFFICIAL_TIME_TO_FULL_KEY, "充满剩余时间", 90),
        BatteryRowSpec(OFFICIAL_CAPACITY_LEVEL_KEY, "容量档位", 100),
        BatteryRowSpec(OFFICIAL_TECHNOLOGY_KEY, "电池技术", 110),
        BatteryRowSpec(OFFICIAL_FIRST_USE_KEY, "首次使用日期", 130),
        BatteryRowSpec(OFFICIAL_PRODUCTION_KEY, "生产日期", 140),
        BatteryRowSpec(OFFICIAL_DAYS_TO_FULL_KEY, "定时满充倒计时", 150),
    )

    fun dynamicRowSpecs(): List<BatteryRowSpec> = dynamicSpecs

    fun keepOfficialKey(key: String?): Boolean = key != null && key in officialKeepKeys

    fun keptOfficialKeys(): Set<String> = officialKeepKeys

    fun capacityMahText(raw: Long?): String? =
        if (raw != null && raw > 0L) "${raw / 1000L} mAh" else null

    fun maxCapacityPercent(design: Long?, full: Long?): Int? {
        if (design == null || design <= 0L || full == null || full <= 0L) return null
        val rounded = round(full.toDouble() / design.toDouble() * 100.0).toInt()
        return if (rounded > 100) 100 else rounded.takeIf { it >= 1 }
    }

    fun percentText(percent: Int?): String? =
        percent?.takeIf { it in 1..100 }?.let { "$it%" }

    fun voltageText(raw: Int?): String? =
        normalizeVoltageMilliVolt(raw?.toLong())?.let { "$it mV" }

    /** 官方 getter 与 sysfs 可能返回微伏，统一换算为毫伏并过滤异常值。 */
    fun normalizeVoltageMilliVolt(raw: Long?): Int? {
        if (raw == null || raw <= 0L) return null
        val mv = if (raw > 100_000L) raw / 1000L else raw
        return mv.takeIf { it in 1L..30_000L }?.toInt()
    }

    fun normalizeCurrentMilliAmp(raw: Int): Int =
        if (abs(raw.toLong()) >= 10000L) raw / 1000 else raw

    fun currentText(raw: Int?): String =
        "${normalizeCurrentMilliAmp(raw ?: 0)} mA"

    fun batteryStatusText(status: Int): String? = when (status) {
        2 -> "充电中"
        3 -> "放电中"
        4 -> "未在充电"
        5 -> "已充满"
        else -> null
    }

    fun healthStatusText(health: Int?): String? = when (health) {
        2 -> "良好"
        3 -> "过热"
        4 -> "损坏"
        5 -> "电压过高"
        6 -> "故障"
        7 -> "过冷"
        else -> null
    }

    fun capacityLevelText(sysfsLevel: String?, health: Int?): String =
        nonBlankOrNull(sysfsLevel) ?: when (health) {
            2 -> "良好"
            3 -> "过热"
            4 -> "损坏"
            5 -> "电压过高"
            7 -> "过冷"
            else -> "Normal"
        }

    fun timeToFullText(remainingMs: Long?): String {
        val value = remainingMs ?: -1L
        return if (value > 0L) "${value / 60_000L} min" else "0 min"
    }

    fun isAlwaysProtectMode(mode: Int): Boolean = mode == PROTECT_MODE_ALWAYS

    fun isNextFullChargeScheduled(lastFullyChargeTimeMs: Long, nowMs: Long): Boolean {
        if (lastFullyChargeTimeMs <= 0L) return true
        return lastFullyChargeTimeMs + FULL_CHARGE_CYCLE_MS - nowMs <= 0L
    }

    fun daysToFullChargeText(lastFullyChargeTimeMs: Long, nowMs: Long): String {
        if (lastFullyChargeTimeMs <= 0L) return "已准备好"
        val remainingMs = lastFullyChargeTimeMs + FULL_CHARGE_CYCLE_MS - nowMs
        if (remainingMs <= 0L) return "已准备好"
        val days = remainingMs / ONE_DAY_MS
        return if (days > 0L) "还剩 ${days} 天" else "不足 1 天"
    }

    fun toggledLastFullyChargeTimeMs(scheduled: Boolean, nowMs: Long): Long =
        if (scheduled) nowMs else 1L

    fun isValidBatteryDate(candidate: String?): Boolean {
        val value = candidate?.trim() ?: return false
        if (value.length != 8 || !value.all { it in '0'..'9' }) return false
        if (value == "00000000" || value == "99999999") return false
        return runCatching {
            val sdf = SimpleDateFormat("yyyyMMdd", Locale.US).apply { isLenient = false }
            val parsed = sdf.parse(value) ?: return false
            sdf.format(parsed) == value
        }.getOrDefault(false)
    }

    fun formatBatteryDate(candidate: String?): String? {
        val value = candidate?.trim() ?: return null
        if (!isValidBatteryDate(value)) return null
        return runCatching {
            val parsed = SimpleDateFormat("yyyyMMdd", Locale.US).apply { isLenient = false }
                .parse(value) ?: return null
            val cal = Calendar.getInstance().apply { time = parsed }
            "${cal.get(Calendar.YEAR)}年${cal.get(Calendar.MONTH) + 1}月"
        }.getOrNull()
    }

    fun secondsToYyyyMmDd(seconds: Long): String? {
        if (seconds <= 0L) return null
        return runCatching {
            SimpleDateFormat("yyyyMMdd", Locale.US).format(Date(seconds * 1000L))
        }.getOrNull()
    }

    fun parseCycleCount(value: Any?): Int? {
        val parsed = when (value) {
            is Int -> value
            is Long -> value.takeIf { it in 0L..1_000_000L }?.toInt() ?: return null
            is Number -> value.toLong().takeIf { it in 0L..1_000_000L }?.toInt() ?: return null
            is String -> value.trim().toIntOrNull() ?: return null
            else -> return null
        }
        return parsed.takeIf { it in 0..1_000_000 }
    }

    fun selectCycleCount(candidates: List<Int?>): Int? {
        val values = candidates.filterNotNull()
        return values.firstOrNull { it > 0 } ?: values.firstOrNull()
    }

    fun cycleText(cycles: Int?): String? =
        cycles?.takeIf { it in 0..1_000_000 }?.toString()

    fun nonBlankOrNull(text: String?): String? =
        text?.trim()?.takeIf { it.isNotEmpty() }
}

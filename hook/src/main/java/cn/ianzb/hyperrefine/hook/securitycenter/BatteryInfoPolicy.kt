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
)

/** 更多电池信息纯格式化与保护名单判定。 */
internal object MoreBatteryInfoPolicy {
    private val officialKeepKeys = setOf(
        "reference_cycle_count",
        "reference_production_date",
        "reference_first_use_date",
    )

    const val OFFICIAL_CYCLE_KEY = "reference_cycle_count"
    const val OFFICIAL_PRODUCTION_KEY = "reference_production_date"
    const val OFFICIAL_FIRST_USE_KEY = "reference_first_use_date"

    const val KEY_DESIGN = "hr_batt_design_capacity"
    const val KEY_FULL = "hr_batt_full_capacity"
    const val KEY_MAX_PERCENT = "hr_batt_max_capacity"
    const val KEY_VOLTAGE = "hr_batt_voltage"
    const val KEY_CURRENT = "hr_batt_current_now"
    const val KEY_STATUS = "hr_batt_status"
    const val KEY_TECHNOLOGY = "hr_batt_technology"

    private val customSpecs = listOf(
        BatteryRowSpec(KEY_DESIGN, "设计容量"),
        BatteryRowSpec(KEY_FULL, "当前满充容量"),
        BatteryRowSpec(KEY_MAX_PERCENT, "最大容量比"),
        BatteryRowSpec(KEY_VOLTAGE, "电池电压"),
        BatteryRowSpec(KEY_CURRENT, "当前电流"),
        BatteryRowSpec(KEY_STATUS, "充电状态"),
        BatteryRowSpec(KEY_TECHNOLOGY, "电池技术"),
    )

    fun customRowSpecs(): List<BatteryRowSpec> = customSpecs

    fun keepOfficialKey(key: String?): Boolean = key != null && key in officialKeepKeys

    fun capacityMahText(raw: Long?): String? =
        if (raw != null && raw > 0L) "${raw / 1000L} mAh" else null

    fun maxCapacityPercent(design: Long?, full: Long?): Int? {
        if (design == null || design <= 0L || full == null || full <= 0L) return null
        val rounded = round(full.toDouble() / design.toDouble() * 100.0).toInt()
        return if (rounded > 100) 100 else rounded.takeIf { it >= 1 }
    }

    fun percentText(percent: Int?): String? =
        percent?.takeIf { it in 1..100 }?.let { "$it%" }

    fun voltageText(mv: Int?): String? =
        if (mv != null && mv > 0) "$mv mV" else null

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

    fun cycleText(cycles: Int?): String? =
        cycles?.takeIf { it >= 0 }?.toString()

    fun nonBlankOrNull(text: String?): String? =
        text?.trim()?.takeIf { it.isNotEmpty() }
}

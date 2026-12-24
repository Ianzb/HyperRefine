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

import java.io.File

internal const val BATTERY_INFO_CATEGORY_KEY = "preference_key_category_battery_info"
internal const val BATTERY_HEALTH_KEY = "reference_battery_health"

internal fun readSysfsLine(path: String): String? = runCatching {
    val file = File(path)
    if (!file.isFile || !file.canRead()) return null
    file.bufferedReader().use { it.readLine()?.trim()?.takeIf { line -> line.isNotEmpty() } }
}.getOrNull()

internal fun readFirstSysfsLine(paths: List<String>): String? {
    for (path in paths) {
        readSysfsLine(path)?.let { return it }
    }
    return null
}

internal fun readFirstSysfsPositiveLong(paths: List<String>): Long? {
    for (path in paths) {
        val v = readSysfsLine(path)?.toLongOrNull()
        if (v != null && v > 0L) return v
    }
    return null
}

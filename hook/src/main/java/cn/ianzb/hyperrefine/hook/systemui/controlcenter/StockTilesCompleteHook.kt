/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemui.controlcenter

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Method

internal object StockTilesPolicy {
    const val MIN_PAD_SMALLEST_WIDTH_DP: Int = 600

    /**
     * 当前 ROM `MiuiQSFactory.createTile(String)` 字节码逐一提取并核实的 41 个内置非自定义规格
     * （排除 `"custom("` 前缀判断、日志串与插件 map 分支）。
     */
    val FACTORY_BUILTIN_SPECS: Set<String> = setOf(
        "airplane",
        "alarm",
        "aspectratioswitch",
        "autobrightness",
        "batterysaver",
        "bt",
        "cameratoggle",
        "cell",
        "color_correction",
        "controls",
        "coolingfan",
        "dark",
        "edit",
        "flashlight",
        "googlehome",
        "googlepay",
        "gps",
        "hotspot",
        "inversion",
        "mictoggle",
        "mute",
        "nfc",
        "night",
        "onehanded",
        "papermode",
        "quietmode",
        "reduce_brightness",
        "rotation",
        "satellite",
        "saver",
        "screenlock",
        "screenshot",
        "settings",
        "sync",
        "taskmanager",
        "vibrate",
        "vowifi1",
        "vowifi2",
        "wallet",
        "wifi",
        "work",
    )

    private const val RAW_STOCK_PHONE: String =
        "reduce_brightness,vowifi1,vowifi2,cell,wifi,bt,airplane,autobrightness,mute,screenshot," +
            "flashlight,rotation,screenlock,dtmdtm,scanner,papermode,night,quietmode,batterysaver," +
            "uwb_shp,aitranslate,aisubtitles,freeformhang,vibrate,hotspot,sync,wirelesspower,nfc," +
            "dolbyatomssound,gps,edit,hearingassisttile,controls,wallet,inversion,saver,dark," +
            "onehanded,color_correction,user,dnd,taskmanager,settings,camerahandle,carsickness,voicetrans"

    private const val RAW_STOCK_PAD: String =
        "reduce_brightness,vowifi1,vowifi2,cell,wifi,rotation,airplane,mute,screenshot,bt," +
            "autobrightness,screenlock,dtmdtm,night,papermode,quietmode,batterysaver,gps,flashlight," +
            "scanner,freeformhang,vibrate,hotspot,sync,wirelesspower,nfc,dolbyatomssound,edit," +
            "controls,workmode,wallet,inversion,saver,dark,onehanded,color_correction,user,dnd," +
            "taskmanager,settings,carsickness,voicetrans"

    val STOCK_CANDIDATES_PHONE: List<String> = parseSpecList(RAW_STOCK_PHONE)
    val STOCK_CANDIDATES_PAD: List<String> = parseSpecList(RAW_STOCK_PAD)

    fun parseSpecList(raw: String): List<String> {
        val seen = LinkedHashSet<String>()
        for (part in raw.split(',')) {
            val trimmed = part.trim()
            if (trimmed.isNotEmpty()) seen.add(trimmed)
        }
        return seen.toList()
    }

    fun isPadSmallestWidth(smallestScreenWidthDp: Int): Boolean =
        smallestScreenWidthDp >= MIN_PAD_SMALLEST_WIDTH_DP

    /** 仅保留当前 `MiuiQSFactory` 内置分支能直接创建的非自定义规格，避免产生 null / 不可创建项。 */
    fun selectSupportedExtras(
        candidates: Collection<String>,
        supportedBuiltins: Set<String> = FACTORY_BUILTIN_SPECS,
    ): List<String> {
        val result = LinkedHashSet<String>()
        for (candidate in candidates) {
            val trimmed = candidate.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("custom(") || trimmed.startsWith("custom_")) continue
            if (trimmed in supportedBuiltins) result.add(trimmed)
        }
        return result.toList()
    }

    /**
     * 基于当前返回值增量合并：原规格（含 `custom_*` 等自定义项）保持原顺序在前，补全项去重追加在后。
     */
    fun mergeStockTiles(original: String?, extras: Collection<String>): String {
        val merged = LinkedHashSet<String>()
        if (!original.isNullOrBlank()) {
            for (part in original.split(',')) {
                val trimmed = part.trim()
                if (trimmed.isNotEmpty()) merged.add(trimmed)
            }
        }
        for (extra in extras) {
            val trimmed = extra.trim()
            if (trimmed.isNotEmpty()) merged.add(trimmed)
        }
        return merged.joinToString(",")
    }

    fun isMethodSignature(
        method: Method?,
        expectedName: String,
        expectedParamTypeNames: List<String>,
        expectedReturnTypeName: String,
    ): Boolean {
        if (method == null || method.name != expectedName) return false
        if (method.returnType.name != expectedReturnTypeName) return false
        return method.parameterTypes.map { it.name } == expectedParamTypeNames
    }
}

/**
 * 补全控制中心可选磁贴列表。
 *
 * `MiuiQSHostAdapter.getStockTiles()` 在当前 ROM 返回 `String`（非 List），下游插件编辑页
 * `TileQueryHelper.getTilesStock` 反射读取该方法返回值，再过滤已添加 / 排除项与 `edit`、
 * `custom(...)` 模板后逐个调 `host.createTile(spec)` 并检查 `isAvailable()`；只把规格加入可选列表，
 * 不会自动铺到已展开面板。after 只基于 `param.result` 增量合并去重，不覆盖自定义磁贴。
 */
class StockTilesCompleteHook : BaseHook() {

    override val key: String = ControlCenterExtraKeys.STOCK_TILES_COMPLETE

    @Volatile
    private var cachedExtras: List<String>? = null

    override fun init() {
        val cl = target.classLoader ?: throw IllegalStateException("$tag: SystemUI classLoader is null")
        val hostAdapterCls = findClassOrNull(HOST_ADAPTER_CLASS, cl)
            ?: throw ClassNotFoundException(HOST_ADAPTER_CLASS)
        val getStockTilesMethod = hostAdapterCls.methodOrNull("getStockTiles")
            ?: throw NoSuchMethodException("$tag: getStockTiles missing")
        val getUserContextMethod = hostAdapterCls.methodOrNull("getUserContext")
            ?: throw NoSuchMethodException("$tag: getUserContext missing")
        val factoryCls = findClassOrNull(QS_FACTORY_CLASS, cl)
            ?: throw ClassNotFoundException(QS_FACTORY_CLASS)
        val createTileMethod = factoryCls.methodOrNull("createTile", String::class.java)
            ?: throw NoSuchMethodException("$tag: MiuiQSFactory.createTile(String) missing")

        check(StockTilesPolicy.isMethodSignature(getStockTilesMethod, "getStockTiles", emptyList(), "java.lang.String"))
        check(
            StockTilesPolicy.isMethodSignature(
                getUserContextMethod,
                "getUserContext",
                emptyList(),
                "android.content.Context",
            )
        )
        check(
            StockTilesPolicy.isMethodSignature(
                createTileMethod,
                "createTile",
                listOf("java.lang.String"),
                "com.android.systemui.plugins.qs.QSTile",
            )
        )

        safeAfter(getStockTilesMethod, "$tag.getStockTiles") { param ->
            val host = param.thisObject ?: return@safeAfter
            val extras = cachedExtras ?: run {
                val candidates = if (resolveIsPad(host, getUserContextMethod)) {
                    StockTilesPolicy.STOCK_CANDIDATES_PAD
                } else {
                    StockTilesPolicy.STOCK_CANDIDATES_PHONE
                }
                StockTilesPolicy.selectSupportedExtras(candidates).also { cachedExtras = it }
            }
            param.result = StockTilesPolicy.mergeStockTiles(param.result as? String, extras)
        }
    }

    private fun resolveIsPad(host: Any, getUserContextMethod: Method): Boolean {
        return try {
            val context = getUserContextMethod.invoke(host) as? Context ?: return false
            StockTilesPolicy.isPadSmallestWidth(context.resources.configuration.smallestScreenWidthDp)
        } catch (_: Throwable) {
            false
        }
    }

    companion object {
        private const val HOST_ADAPTER_CLASS =
            "com.android.systemui.qs.pipeline.domain.adapter.MiuiQSHostAdapter"
        private const val QS_FACTORY_CLASS = "com.android.systemui.qs.tileimpl.MiuiQSFactory"
    }
}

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

import android.os.Bundle
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys as SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Modifier

/** 应用管理默认排序下拉值映射（纯逻辑）。 */
internal object AppDefaultSortPolicy {
    const val LEGACY_SORT_KEY = "current_sory_type"
    const val MODERN_SORT_KEY = "current_sort_type"
    const val DEFAULT_ENTRY_VALUE = "0"

    fun parseOrder(raw: String?): Int? = raw?.trim()?.toIntOrNull()

    /** 0 为默认不改排序；1..4 对应宿主 0..3（名称、使用频率、存储、安装时间）。 */
    fun sortValueForOrder(order: Int): Int? =
        if (order in 1..4) order - 1 else null

    fun sortValueFromRaw(raw: String?): Int? =
        parseOrder(raw)?.let { sortValueForOrder(it) }

    fun sortExtrasForRaw(raw: String?): Map<String, Int>? =
        sortValueFromRaw(raw)?.let { value ->
            mapOf(LEGACY_SORT_KEY to value, MODERN_SORT_KEY to value)
        }
}

/**
 * 应用管理列表默认排序（下拉 5 档，实时读取配置）。
 *
 * 当前 13.8.0 DEX 核实：`ManageFragment.onActivityCreated(Bundle)` 只在 Bundle 非 null 时
 * 执行 `bundle.getInt("current_sory_type")` 写入排序字段（`onSaveInstanceState` 也写同键），
 * 因此 before 中 Bundle 为 null 时新建并 `setArg(0, ...)` 回填，同时写入 `current_sory_type`
 * 与 `current_sort_type` 两个键；`AppManagerMainActivity.onCreate` before 同步写入。
 */
class AppDefaultSortHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.APP_DEFAULT_SORT

    override fun init() {
        val loader = target.classLoader
        val activityClass = Class.forName(MAIN_ACTIVITY_CLASS, false, loader)
        val fragmentClass = Class.forName(MANAGE_FRAGMENT_CLASS, false, loader)

        val onCreate = activityClass.getDeclaredMethod("onCreate", Bundle::class.java)
        check(onCreate.returnType == Void.TYPE && !Modifier.isAbstract(onCreate.modifiers)) {
            "$tag: AppManagerMainActivity.onCreate invalid"
        }

        val onActivityCreated = fragmentClass.getDeclaredMethod(
            "onActivityCreated",
            Bundle::class.java,
        )
        check(
            onActivityCreated.declaringClass == fragmentClass &&
                onActivityCreated.returnType == Void.TYPE &&
                !Modifier.isAbstract(onActivityCreated.modifiers),
        ) { "$tag: ManageFragment.onActivityCreated invalid" }

        safeBefore(onCreate, label = "app_default_sort_activity") { param ->
            writeSortBundle(param.args.getOrNull(0) as? Bundle)?.let { param.setArg(0, it) }
        }
        safeBefore(onActivityCreated, label = "app_default_sort_fragment") { param ->
            writeSortBundle(param.args.getOrNull(0) as? Bundle)?.let { param.setArg(0, it) }
        }
    }

    private fun writeSortBundle(original: Bundle?): Bundle? {
        val extras = AppDefaultSortPolicy.sortExtrasForRaw(
            HookPrefs.getString(SecurityCenterExtraKeys.APP_DEFAULT_SORT, AppDefaultSortPolicy.DEFAULT_ENTRY_VALUE),
        ) ?: return null
        val target = original ?: Bundle()
        for ((key, value) in extras) {
            target.putInt(key, value)
        }
        return target
    }

    private companion object {
        const val MAIN_ACTIVITY_CLASS = "com.miui.appmanager.AppManagerMainActivity"
        const val MANAGE_FRAGMENT_CLASS = "com.miui.appmanager.fragment.ManageFragment"
    }
}

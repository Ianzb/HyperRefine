/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.externalstorage

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Modifier

internal object StorageFolderPolicy {
    /** 严格匹配 shouldBlockDirectoryFromTree(String)Z。 */
    fun isBlockDirectoryMethodSig(
        parameterTypes: List<Class<*>>?,
        returnType: Class<*>?,
    ): Boolean =
        parameterTypes != null &&
            parameterTypes.size == 1 &&
            parameterTypes[0] == String::class.java &&
            returnType == java.lang.Boolean.TYPE

    fun hookedBlockResult(): Boolean = false
}

/** 相关功能：仅解除 ExternalStorageProvider 目录树层面「文件夹不可使用」拦截。 */
class DisableFolderCantUseHook : BaseHook() {
    override val key: String = ExternalStorageExtraKeys.DISABLE_FOLDER_CANT_USE

    override fun init() {
        val cls = findClassOrNull("com.android.externalstorage.ExternalStorageProvider", target.classLoader)
            ?: throw ClassNotFoundException("com.android.externalstorage.ExternalStorageProvider")
        val method = cls.methodOrNull("shouldBlockDirectoryFromTree", String::class.java)
            ?: throw NoSuchMethodException("shouldBlockDirectoryFromTree(String)")
        check(
            !Modifier.isAbstract(method.modifiers) &&
                StorageFolderPolicy.isBlockDirectoryMethodSig(
                    method.parameterTypes.toList(),
                    method.returnType,
                ),
        ) { "unexpected shouldBlockDirectoryFromTree signature" }

        safeBefore(method, label = "hook") { param ->
            param.setResultValue(StorageFolderPolicy.hookedBlockResult())
        }
    }
}

class ExternalStorageExtraLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("com.android.externalstorage")

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != ExternalStorageExtraKeys.TARGET || target.isSystemServer) return
        initHook(
            DisableFolderCantUseHook(),
            HookPrefs.getBoolean(ExternalStorageExtraKeys.DISABLE_FOLDER_CANT_USE, false),
        )
    }
}

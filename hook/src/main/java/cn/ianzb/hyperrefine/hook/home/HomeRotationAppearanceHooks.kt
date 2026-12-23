/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.home

import android.app.Activity
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

internal object HomeLauncherPolicy {
    /** onCreate(Bundle) 签名校验（expectedParamType 由调用方传入，保持纯函数不触碰 Android 类型）。 */
    fun isLauncherOnCreateMethodSig(
        parameterTypes: List<Class<*>>?,
        returnType: Class<*>?,
        expectedParamType: Class<*>,
        isAbstract: Boolean,
        isStatic: Boolean,
    ): Boolean =
        parameterTypes != null &&
            parameterTypes.size == 1 &&
            parameterTypes[0] == expectedParamType &&
            returnType == java.lang.Void.TYPE &&
            !isAbstract &&
            !isStatic

    /** 回调内严格按运行时类名等于目标 Launcher 判定，避免误伤其它 Activity。 */
    fun shouldInterceptForLauncher(
        actualClassName: String?,
        expectedClassName: String = HomeExtraKeys.LAUNCHER_ACTIVITY,
    ): Boolean = actualClassName == expectedClassName

    /** 仅替换 uiMode 中夜间模式掩码位，其它 uiMode 位全部保留；follow / 未知值原样返回。 */
    fun resolveUiMode(
        currentUiMode: Int,
        mode: String?,
        nightMask: Int = 0x30,
        nightNo: Int = 0x10,
        nightYes: Int = 0x20,
    ): Int = when (mode) {
        HomeExtraKeys.APPEARANCE_LIGHT -> (currentUiMode and nightMask.inv()) or nightNo
        HomeExtraKeys.APPEARANCE_DARK -> (currentUiMode and nightMask.inv()) or nightYes
        else -> currentUiMode
    }
}

/**
 * 从 Launcher 类沿 superclass 链向下找第一个声明 onCreate(Bundle) 的 ArtMethod，
 * 确保钩住的正是 Launcher 上虚拟分派会命中的同一个方法（避免直接钩 Activity.onCreate 的坑）。
 */
private fun resolveLauncherOnCreateMethod(loader: ClassLoader?): Method {
    val launcherClass = findClassOrNull(HomeExtraKeys.LAUNCHER_ACTIVITY, loader)
        ?: throw ClassNotFoundException(HomeExtraKeys.LAUNCHER_ACTIVITY)
    val onCreate = launcherClass.methodOrNull("onCreate", Bundle::class.java)
        ?: throw NoSuchMethodException("onCreate(Bundle) for ${launcherClass.name}")
    check(
        onCreate.declaringClass.isAssignableFrom(launcherClass) &&
            Activity::class.java.isAssignableFrom(onCreate.declaringClass) &&
            HomeLauncherPolicy.isLauncherOnCreateMethodSig(
                parameterTypes = onCreate.parameterTypes.toList(),
                returnType = onCreate.returnType,
                expectedParamType = Bundle::class.java,
                isAbstract = Modifier.isAbstract(onCreate.modifiers),
                isStatic = Modifier.isStatic(onCreate.modifiers),
            ),
    ) { "invalid Launcher onCreate signature" }
    return onCreate
}

/** 相关功能：桌面全方向旋转（仅 Launcher.onCreate 执行后设为 UNSPECIFIED）。 */
class HomeAllowRotationHook : BaseHook() {
    override val key: String = HomeExtraKeys.ALLOW_ROTATION

    override fun init() {
        val onCreate = resolveLauncherOnCreateMethod(target.classLoader)
        safeAfter(onCreate, label = "hook") { param ->
            val self = param.thisObject ?: return@safeAfter
            if (!HomeLauncherPolicy.shouldInterceptForLauncher(self.javaClass.name)) return@safeAfter
            val activity = self as? Activity ?: return@safeAfter
            try {
                activity.setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED)
            } catch (_: Throwable) {
                // 桌面机型不支持时保持原旋转行为，由外层 safeAfter 与回调隔离兜底。
            }
        }
    }
}

/** 相关功能：桌面外观模式（Light / Dark / follow，onCreate 前应用 OverrideConfiguration）。 */
class HomeAppearanceHook : BaseHook() {
    override val key: String = HomeExtraKeys.APPEARANCE

    private val overrideErrorLogged = AtomicBoolean(false)

    override fun init() {
        val onCreate = resolveLauncherOnCreateMethod(target.classLoader)
        safeBefore(onCreate, label = "hook") { param ->
            val activity = param.thisObject as? Activity ?: return@safeBefore
            if (!HomeLauncherPolicy.shouldInterceptForLauncher(activity.javaClass.name)) {
                return@safeBefore
            }
            val mode = HookPrefs.getString(HomeExtraKeys.APPEARANCE, HomeExtraKeys.APPEARANCE_FOLLOW)
            if (mode != HomeExtraKeys.APPEARANCE_LIGHT && mode != HomeExtraKeys.APPEARANCE_DARK) {
                return@safeBefore
            }
            try {
                val config = Configuration(activity.resources.configuration)
                config.uiMode = HomeLauncherPolicy.resolveUiMode(
                    currentUiMode = config.uiMode,
                    mode = mode,
                    nightMask = Configuration.UI_MODE_NIGHT_MASK,
                    nightNo = Configuration.UI_MODE_NIGHT_NO,
                    nightYes = Configuration.UI_MODE_NIGHT_YES,
                )
                activity.applyOverrideConfiguration(config)
            } catch (error: Throwable) {
                if (overrideErrorLogged.compareAndSet(false, true)) {
                    try {
                        HookHelper.log("Home appearance override skipped", error)
                    } catch (_: Throwable) {
                        // 日志失败不向上抛。
                    }
                }
            }
        }
    }
}

class HomeRotationAppearanceLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("com.miui.home")

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != HomeExtraKeys.TARGET || target.isSystemServer) return

        initHook(
            HomeAllowRotationHook(),
            HookPrefs.getBoolean(HomeExtraKeys.ALLOW_ROTATION, false),
        )
        // 值型下拉项无条件挂载，回调内实时读取 HookPrefs，"follow" 原样放行。
        initHook(HomeAppearanceHook(), true)
    }
}

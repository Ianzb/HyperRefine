/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemui.freeform

import android.view.MotionEvent
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method

internal object FreeformDotPolicy {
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

    /** 谓词覆写值：需要隐藏时返回 false 覆盖原结果，否则返回 null 表示放行原调用。 */
    fun overridePredicateToFalse(enabled: Boolean): Boolean? = if (enabled) false else null

    fun shouldSkipHandleMenu(enabled: Boolean): Boolean = enabled
}

/**
 * 隐藏小窗顶部「三个小点」按钮（`DOT_HIDE`），映射参考 `DisableMiuiMultiWinSwitch`。
 *
 * 参考只跳过 `MiuiDecorationDotView.onDraw`，会留下看不见的触摸热区。当前 `wm-shell` 字节码核实：
 * - `MiuiDecorationDot.shouldShowCaption()Z` 是官方顶部小圆点 caption 可见性谓词；返回 false 时
 *   `updateRootView` 会调用 `WindowContainerTransaction.setHasDot(token, false)` 并走
 *   `releaseViews("shouldCaption=false")`（`result.mRoot` 置 null），由系统官方路径释放 View 与 Surface；
 * - `MiuiDecorationController.isTouchInTopCaption(MotionEvent)Z` 调用 `MiuiDecorationDot.isTouchedInCaption(MotionEvent)Z`
 *   判定顶部小圆点触摸热区，同步返回 false 保证残留窗口期间也不会误触小圆点。
 * 两者同时解析成功才挂载（fail-closed），不自建 View、不注入输入。
 */
class FreeformDotHideHook : BaseHook() {

    override val key: String = FreeformExtraKeys.DOT_HIDE

    override fun init() {
        val cl = target.classLoader ?: throw IllegalStateException("$tag: SystemUI classLoader is null")
        val dotClass = findClassOrNull(MIUI_DECORATION_DOT_CLASS, cl)
            ?: throw ClassNotFoundException(MIUI_DECORATION_DOT_CLASS)
        val shouldShowCaption = dotClass.methodOrNull("shouldShowCaption")
            ?: throw NoSuchMethodException("$tag: MiuiDecorationDot.shouldShowCaption missing")
        val isTouchedInCaption = dotClass.methodOrNull("isTouchedInCaption", MotionEvent::class.java)
            ?: throw NoSuchMethodException("$tag: MiuiDecorationDot.isTouchedInCaption missing")

        check(FreeformDotPolicy.isMethodSignature(shouldShowCaption, "shouldShowCaption", emptyList(), "boolean"))
        check(
            FreeformDotPolicy.isMethodSignature(
                isTouchedInCaption,
                "isTouchedInCaption",
                listOf("android.view.MotionEvent"),
                "boolean",
            )
        )

        val prefKey = FreeformExtraKeys.DOT_HIDE
        safeBefore(shouldShowCaption, "$tag.shouldShowCaption") { param ->
            val override = FreeformDotPolicy.overridePredicateToFalse(HookPrefs.getBoolean(prefKey, false))
                ?: return@safeBefore
            param.setResultValue(override)
        }
        safeBefore(isTouchedInCaption, "$tag.isTouchedInCaption") { param ->
            val override = FreeformDotPolicy.overridePredicateToFalse(HookPrefs.getBoolean(prefKey, false))
                ?: return@safeBefore
            param.setResultValue(override)
        }
    }

    companion object {
        internal const val MIUI_DECORATION_DOT_CLASS =
            "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.decoration.MiuiDecorationDot"
    }
}

/**
 * 禁用小窗顶部「三个小点」快捷菜单弹出（`DOT_DISABLE`），映射参考 `RemoveMiuiMultiWinSwitch`。
 *
 * 跳过 `MiuiDecorationDot.createHandleMenu(int, String)V`（当前 ROM 为 private void 实例方法，
 * 回调 `setResultValue(null)` 跳过创建手柄菜单）即不再弹出小圆点快捷菜单，不改动其它窗口装饰逻辑。
 */
class FreeformDotDisableHook : BaseHook() {

    override val key: String = FreeformExtraKeys.DOT_DISABLE

    override fun init() {
        val cl = target.classLoader ?: throw IllegalStateException("$tag: SystemUI classLoader is null")
        val dotClass = findClassOrNull(FreeformDotHideHook.MIUI_DECORATION_DOT_CLASS, cl)
            ?: throw ClassNotFoundException(FreeformDotHideHook.MIUI_DECORATION_DOT_CLASS)
        val createHandleMenu = dotClass.methodOrNull(
            "createHandleMenu",
            Int::class.javaPrimitiveType!!,
            String::class.java,
        ) ?: throw NoSuchMethodException("$tag: MiuiDecorationDot.createHandleMenu(int, String) missing")

        check(
            FreeformDotPolicy.isMethodSignature(
                createHandleMenu,
                "createHandleMenu",
                listOf("int", "java.lang.String"),
                "void",
            )
        )

        val prefKey = FreeformExtraKeys.DOT_DISABLE
        safeBefore(createHandleMenu, "$tag.createHandleMenu") { param ->
            if (!FreeformDotPolicy.shouldSkipHandleMenu(HookPrefs.getBoolean(prefKey, false))) return@safeBefore
            param.setResultValue(null)
        }
    }
}

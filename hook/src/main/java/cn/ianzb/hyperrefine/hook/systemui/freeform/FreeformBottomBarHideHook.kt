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

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object FreeformBottomBarPolicy {
    const val WINDOWING_MODE_FREEFORM: Int = 5

    fun isFreeformWindowingMode(windowingMode: Int?): Boolean =
        windowingMode == WINDOWING_MODE_FREEFORM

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

    fun isIntInstanceField(field: Field?, expectedName: String): Boolean =
        field != null &&
            field.name == expectedName &&
            field.type.name == "int" &&
            !Modifier.isStatic(field.modifiers)
}

/**
 * 隐藏小窗底部手势提示线（`BOTTOM_BAR_HIDE`）。
 *
 * 当前 `wm-shell` 字节码核实：
 * - `MiuiDecorationInfo.getFreeformBottomCaptionHeight()I` 为 `public static` 小窗专用高度方法，返回 `int` 改为 0；
 * - `MiuiDecorationBottom.getBottomCaptionHeight()I` 返回 `int`，非多窗分屏分支会直接返回
 *   `getBottomCaptionHeightFreeform()` 非零高度（仅 hook 前者不足以完全隐藏小窗底栏），故一并 hook，
 *   仅当 `mWindowingMode`（父类 `MiuiDecorationBase` 的 `int` 字段）== 5（`WINDOWING_MODE_FREEFORM`）时返回 0，
 *   其它窗口模式放行原值，不影响全屏手势导航提示线；
 * - 参考里的 `mMiuiDecorationBottomView` 字段在当前 ROM 不存在，不做 View alpha 分支。
 * 两个 int 高度方法与字段全部解析校验通过后才挂载，任一缺失 fail-closed。
 */
class FreeformBottomBarHideHook : BaseHook() {

    override val key: String = FreeformExtraKeys.BOTTOM_BAR_HIDE

    override fun init() {
        val cl = target.classLoader ?: throw IllegalStateException("$tag: SystemUI classLoader is null")
        val infoCls = findClassOrNull(DECORATION_INFO_CLASS, cl)
            ?: throw ClassNotFoundException(DECORATION_INFO_CLASS)
        val bottomCls = findClassOrNull(DECORATION_BOTTOM_CLASS, cl)
            ?: throw ClassNotFoundException(DECORATION_BOTTOM_CLASS)

        val freeformHeightMethod = infoCls.methodOrNull("getFreeformBottomCaptionHeight")
            ?: throw NoSuchMethodException("$tag: getFreeformBottomCaptionHeight missing")
        val bottomHeightMethod = bottomCls.methodOrNull("getBottomCaptionHeight")
            ?: throw NoSuchMethodException("$tag: getBottomCaptionHeight missing")
        val windowingModeField = bottomCls.fieldOrNull("mWindowingMode")
            ?: throw NoSuchFieldException("$tag: mWindowingMode missing")

        check(
            FreeformBottomBarPolicy.isMethodSignature(
                freeformHeightMethod,
                "getFreeformBottomCaptionHeight",
                emptyList(),
                "int",
            ) && Modifier.isStatic(freeformHeightMethod.modifiers)
        )
        check(
            FreeformBottomBarPolicy.isMethodSignature(
                bottomHeightMethod,
                "getBottomCaptionHeight",
                emptyList(),
                "int",
            ) && !Modifier.isStatic(bottomHeightMethod.modifiers)
        )
        check(FreeformBottomBarPolicy.isIntInstanceField(windowingModeField, "mWindowingMode"))

        val prefKey = FreeformExtraKeys.BOTTOM_BAR_HIDE
        safeBefore(freeformHeightMethod, "$tag.getFreeformBottomCaptionHeight") { param ->
            if (!HookPrefs.getBoolean(prefKey, false)) return@safeBefore
            param.setResultValue(0)
        }
        safeBefore(bottomHeightMethod, "$tag.getBottomCaptionHeight") { param ->
            if (!HookPrefs.getBoolean(prefKey, false)) return@safeBefore
            val owner = param.thisObject ?: return@safeBefore
            val mode = windowingModeField.getInt(owner)
            if (FreeformBottomBarPolicy.isFreeformWindowingMode(mode)) {
                param.setResultValue(0)
            }
        }
    }

    companion object {
        private const val DECORATION_INFO_CLASS =
            "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.decoration.MiuiDecorationInfo"
        private const val DECORATION_BOTTOM_CLASS =
            "com.android.wm.shell.multitasking.miuimultiwinswitch.miuiwindowdecor.decoration.MiuiDecorationBottom"
    }
}

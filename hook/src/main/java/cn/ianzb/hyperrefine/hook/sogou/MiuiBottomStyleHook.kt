/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.sogou

import android.content.Context
import android.inputmethodservice.InputMethodService
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import cn.ianzb.hyperrefine.hook.xposed.setStaticNonFinalInt
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** MIUI 全面屏底栏纯逻辑。 */
internal object MiuiBottomStylePolicy {
    /** 仅允许写入非 final 的 static int 支持缓存字段。 */
    fun isWritableSupportIntField(modifiers: Int, type: Class<*>): Boolean =
        Modifier.isStatic(modifiers) &&
            !Modifier.isFinal(modifiers) &&
            type == Int::class.javaPrimitiveType

    /**
     * 参考 `UnlockIme.customizeBottomViewColor` 的颜色换算：
     * 返回 `[bottomColor, iconColorUnpressed, iconColorPressed]`，`navBarColor == 0` 时返回 null 表示不处理。
     */
    fun bottomViewColors(navBarColor: Int): IntArray? {
        if (navBarColor == 0) return null
        val inverted = -1 - navBarColor
        return intArrayOf(
            navBarColor,
            inverted or -0x1000000,
            inverted or 0x66000000,
        )
    }
}

/**
 * 第三方输入法 MIUI 风格全面屏优化（只作用于目标输入法进程 `com.sohu.inputmethod.sogou.xiaomi` 的
 * MIUI 风格分支；不做 AOSP 原生风格，不加 `system` 作用域，不 hook 不存在的 `isXiaoAiEnable` /
 * `InputMethodServiceStubImpl`）。
 *
 * 已在当前 `miui-framework` bin 逐一核对：
 * - `android.inputmethodservice.InputMethodServiceInjector.isImeSupport(Context)Z`（private static）→ before true；
 * - `sIsImeSupport:I`（private static，access `0xa`，非 final）→ 初始化写 1，并在 `addMiuiBottomView` before 复核保持；
 * - `addMiuiBottomView(LayoutInflater, ViewGroup, ViewGroup, View, ViewGroup, InputMethodManager, InputMethodService)V`
 *   （7 参实例 void 方法）after → 用记录的导航栏颜色调用同类的
 *   `customizeBottomViewColor(Z, I, I, I)V`（已核实 `public static`）调整官方底图颜色；
 * - `com.android.internal.policy.PhoneWindow.setNavigationBarColor(int)V` after 记录非零导航栏色并应用底图颜色
 *   （与参考 `UnlockIme.setPhraseBgColor` 一致，只改官方底图颜色，不 addView、不改高度 LayoutParams）。
 * - `sIsMiuiBottomSupport` 由框架 `<clinit>` 按 `ro.miui.support_miui_ime_bottom` 初始化（本机为 1），
 *   `sIsCanLoadPlugin` 由 `addMiuiBottomView` 自行计算，参考均未写这两个字段，故复刻也不写。
 */
class MiuiBottomStyleHook : BaseHook() {

    override val key: String = ImeExtraKeys.MIUI_BOTTOM_STYLE

    @Volatile
    private var navBarColor: Int = 0

    override fun init() {
        val injectorClass = loadFrameworkClass(IMS_INJECTOR_CLASS, target.classLoader)
            ?: throw IllegalStateException("$tag: InputMethodServiceInjector not found")

        val isImeSupportMethod = injectorClass.methodOrNull("isImeSupport", Context::class.java)
            ?: throw IllegalStateException("$tag: isImeSupport(Context) not found")
        check(
            isImeSupportMethod.returnType == Boolean::class.javaPrimitiveType &&
                isImeSupportMethod.parameterTypes.contentEquals(arrayOf(Context::class.java)) &&
                !Modifier.isAbstract(isImeSupportMethod.modifiers),
        ) { "$tag: unexpected isImeSupport signature" }

        // 先解析全部可选辅助成员，全部检查完毕后统一挂载。
        val supportField = injectorClass.fieldOrNull("sIsImeSupport")?.takeIf { field ->
            MiuiBottomStylePolicy.isWritableSupportIntField(field.modifiers, field.type)
        }

        val addBottomMethod = injectorClass.methodOrNull(
            "addMiuiBottomView",
            LayoutInflater::class.java,
            ViewGroup::class.java,
            ViewGroup::class.java,
            View::class.java,
            ViewGroup::class.java,
            InputMethodManager::class.java,
            InputMethodService::class.java,
        )?.takeIf { m ->
            m.returnType == Void::class.javaPrimitiveType &&
                m.declaringClass == injectorClass &&
                m.parameterCount == 7 &&
                !Modifier.isAbstract(m.modifiers)
        }

        val intType = Int::class.javaPrimitiveType!!
        val customizeColorMethod = injectorClass.methodOrNull(
            "customizeBottomViewColor",
            Boolean::class.javaPrimitiveType!!,
            intType,
            intType,
            intType,
        )?.takeIf { m ->
            m.returnType == Void::class.javaPrimitiveType &&
                Modifier.isStatic(m.modifiers) &&
                m.declaringClass == injectorClass &&
                m.parameterCount == 4
        }

        val phoneWindowClass = loadFrameworkClass(PHONE_WINDOW_CLASS, target.classLoader)
        val navBarColorMethod = phoneWindowClass
            ?.methodOrNull("setNavigationBarColor", intType)
            ?.takeIf { m ->
                m.returnType == Void::class.javaPrimitiveType &&
                    m.parameterCount == 1 &&
                    m.declaringClass == phoneWindowClass
            }

        // 核心谓词挂载：失败直接抛出让 BaseLoad 标记该键未生效（fail-closed）。
        safeBefore(isImeSupportMethod, label = "ime_miui_is_ime_support") { param ->
            if (HookPrefs.getBoolean(key, false)) {
                param.setResultValue(true)
            }
        }

        // 初始缓存置 1（失败不阻断其它 hook）。
        try {
            setStaticNonFinalInt(injectorClass, "sIsImeSupport", 1)
        } catch (_: Throwable) {
            // 支持缓存写入失败不阻断核心 hook。
        }

        if (addBottomMethod != null) {
            if (supportField != null) {
                safeBefore(addBottomMethod, label = "ime_miui_bottom_restore") { param ->
                    if (!HookPrefs.getBoolean(key, false)) return@safeBefore
                    try {
                        if (supportField.getInt(null) != 1) {
                            setStaticNonFinalInt(injectorClass, "sIsImeSupport", 1)
                        }
                    } catch (_: Throwable) {
                        // 单次恢复失败忽略。
                    }
                }
            }
            if (customizeColorMethod != null) {
                safeAfter(addBottomMethod, label = "ime_miui_bottom_color_after") { param ->
                    if (!HookPrefs.getBoolean(key, false)) return@safeAfter
                    applyBottomViewColor(customizeColorMethod)
                }
            }
        }

        if (navBarColorMethod != null && customizeColorMethod != null) {
            safeAfter(navBarColorMethod, label = "ime_miui_nav_bar_color") { param ->
                if (!HookPrefs.getBoolean(key, false)) return@safeAfter
                val color = param.args.getOrNull(0) as? Int ?: return@safeAfter
                if (color == 0) return@safeAfter
                navBarColor = color
                applyBottomViewColor(customizeColorMethod)
            }
        }
    }

    private fun applyBottomViewColor(customizeMethod: Method) {
        if (!Modifier.isStatic(customizeMethod.modifiers)) return
        val colors = MiuiBottomStylePolicy.bottomViewColors(navBarColor) ?: return
        try {
            customizeMethod.invoke(null, true, colors[0], colors[1], colors[2])
        } catch (_: Throwable) {
            // 调官方底图配色失败不崩输入法。
        }
    }

    private fun loadFrameworkClass(name: String, loader: ClassLoader?): Class<*>? =
        findClassOrNull(name, loader)
            ?: runCatching { Class.forName(name, false, null) }.getOrNull()
            ?: findClassOrNull(name, ClassLoader.getSystemClassLoader())

    private companion object {
        const val IMS_INJECTOR_CLASS = "android.inputmethodservice.InputMethodServiceInjector"
        const val PHONE_WINDOW_CLASS = "com.android.internal.policy.PhoneWindow"
    }
}

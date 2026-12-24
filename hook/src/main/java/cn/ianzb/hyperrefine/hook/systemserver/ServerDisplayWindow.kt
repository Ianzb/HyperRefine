/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemserver

import android.content.pm.ApplicationInfo
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Constructor
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

/** 允许所有旋转开关的覆盖策略：仅开启时改写，关闭后保留系统原生结果。 */
internal object RotationOverridePolicy {
    const val ALLOW_ALL_ROTATION = 1

    fun booleanResult(enabled: Boolean, nativeResult: Boolean): Boolean =
        if (enabled) true else nativeResult

    fun intResult(enabled: Boolean, nativeResult: Int): Int =
        if (enabled) ALLOW_ALL_ROTATION else nativeResult

    fun shouldOverride(enabled: Boolean): Boolean = enabled
}

/** 深色模式放开范围纯判定（无 Android 依赖，供 JVM 单测）。 */
internal object DarkModePolicy {
    /** ApplicationInfo.FLAG_SYSTEM 的位值（1），纯函数内联避免单测加载 Android 类。 */
    private const val FLAG_SYSTEM_MASK: Int = 1
    private const val FIRST_APPLICATION_UID: Int = 10000

    /** 原方法 shouldShowInSettings 中排除的小米/谷歌系统应用包名前缀（已由字节码核对）。 */
    private val VENDOR_SYSTEM_PREFIXES = listOf("com.miui.", "com.xiaomi.", "com.mi.", "com.google.")

    /** 第三方应用判定：非 FLAG_SYSTEM 且 uid >= 10000。 */
    fun shouldAllowThirdPartyApp(flags: Int, uid: Int): Boolean =
        (flags and FLAG_SYSTEM_MASK) == 0 && uid >= FIRST_APPLICATION_UID

    /** 设置列表候选过滤：排除非空以外的厂商系统包名前缀，与 shouldShowInSettings 的前缀过滤一致。 */
    fun isThirdPartyListCandidate(packageName: String?): Boolean =
        !packageName.isNullOrEmpty() && VENDOR_SYSTEM_PREFIXES.none { packageName.startsWith(it) }
}

/** 委托视图：优先返回原白名单条目，未命中时交给 fallback 提供合成条目。 */
private class DelegateSettingsHashMap(
    private val source: Map<Any?, Any?>,
    private val fallbackValue: (Any?) -> Any?,
) : HashMap<Any?, Any?>() {
    override fun get(key: Any?): Any? = source[key] ?: fallbackValue(key)
}

/**
 * 允许屏幕全方向旋转（参考 ScreenRotation，prefs 键 system_framework_screen_all_rotations）。
 *
 * 当前 DEX 核实：`RotationPolicy.areAllRotationsAllowed(Context)Z`、
 * `DisplayRotation.mAllowAllRotations`（private int，非 static 非 final）、
 * `DisplayRotation.getAllowAllRotations()I`（每次读取会重算字段并叠加 Stub/折叠屏覆盖）。
 * 因此除构造器后写字段外，同时 hook `getAllowAllRotations` 返回值与字段，确保不被重算覆盖。
 * 资源替换 `config_allowAllRotations` 本仓 HookHelper 无对应 API，按任务约定不做（不影响前两处主 hook）。
 */
class ScreenRotationHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.ALLOW_ALL_ROTATIONS

    override fun init() {
        val policyClass = findClassOrNull("com.android.internal.view.RotationPolicy", target.classLoader)
            ?: throw ClassNotFoundException("com.android.internal.view.RotationPolicy")
        val rotationClass = findClassOrNull("com.android.server.wm.DisplayRotation", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.wm.DisplayRotation")

        val policyMethods = findPolicyMethods(policyClass)
        val allowField = rotationClass.fieldOrNull("mAllowAllRotations")
            ?.takeIf { f ->
                f.type == Int::class.javaPrimitiveType &&
                    !Modifier.isStatic(f.modifiers) &&
                    !Modifier.isFinal(f.modifiers)
            }
            ?: throw NoSuchFieldException("DisplayRotation.mAllowAllRotations(int non-final) missing")
        val getAllowMethods = rotationClass.methodsNamed("getAllowAllRotations") { m ->
            !Modifier.isAbstract(m.modifiers) && m.returnType == Int::class.javaPrimitiveType
        }
        val constructors: List<Constructor<*>> = rotationClass.declaredConstructors.toList()
        if (policyMethods.isEmpty() || constructors.isEmpty()) {
            throw IllegalStateException("$tag: RotationPolicy or DisplayRotation constructors missing")
        }

        for (m in policyMethods) {
            safeAfter(m, label = "${tag}_areAllRotationsAllowed") { param ->
                val enabled = HookPrefs.getBoolean(key, false)
                val nativeResult = param.result as? Boolean ?: return@safeAfter
                val next = RotationOverridePolicy.booleanResult(enabled, nativeResult)
                if (next != nativeResult) param.result = next
            }
        }
        for (c in constructors) {
            safeAfter(c, label = "${tag}_ctor") { param ->
                if (RotationOverridePolicy.shouldOverride(HookPrefs.getBoolean(key, false))) {
                    val self = param.thisObject ?: return@safeAfter
                    try {
                        allowField.setInt(self, RotationOverridePolicy.ALLOW_ALL_ROTATION)
                    } catch (_: Throwable) {
                    }
                }
            }
        }
        for (m in getAllowMethods) {
            safeAfter(m, label = "${tag}_getAllowAllRotations") { param ->
                val enabled = HookPrefs.getBoolean(key, false)
                if (RotationOverridePolicy.shouldOverride(enabled)) {
                    val self = param.thisObject
                    if (self != null) {
                        try {
                            allowField.setInt(self, RotationOverridePolicy.ALLOW_ALL_ROTATION)
                        } catch (_: Throwable) {
                        }
                    }
                    val nativeResult = param.result as? Int ?: 0
                    param.result = RotationOverridePolicy.intResult(enabled, nativeResult)
                }
            }
        }
    }

    private fun findPolicyMethods(policyClass: Class<*>): List<Method> =
        policyClass.methodsNamed("areAllRotationsAllowed") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == Boolean::class.javaPrimitiveType &&
                m.parameterTypes.size == 1 &&
                m.parameterTypes[0].name == "android.content.Context"
        }
}

/**
 * 放开强制深色应用范围（参考 AllDarkMode，prefs 键 system_framework_allow_all_dark_mode）。
 *
 * 安全修正：参考临时写 `miui.os.Build.IS_INTERNATIONAL_BUILD`，但当前 DEX 中该字段为
 * `public static final boolean`（反射写 static final 在 ART 抛 IllegalAccessException，且红线禁止写）。
 * 字节码分析 `getDarkModeAppList` 显示：对不在 `mForceDarkAppSettings` 中的包，仅在
 * `IS_INTERNATIONAL_BUILD == true` 时才走 `shouldShowInSettings` 分支；而 `info != null` 分支
 * 只要 `info.isShowInSettings()` 为 true 就直接调用宿主自己的 `getAppInfo(...)` 加入列表。
 * 因此在 `getDarkModeAppList` 执行窗口内用 `try/finally` 临时替换非 final 实例字段 `mForceDarkAppSettings`
 * 为委托 HashMap（原有条目优先返回，未命中的第三方候选包返回带 `showInSettings=true` 的模板），
 * `finally` 必恢复原 Map 引用（synchronized 防并发交叉恢复），全程不触碰任何 static final 字段。
 */
class AllDarkModeHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.FORCE_DARK_ALL_APPS

    private val swapLock = Any()
    private val templateCache = ConcurrentHashMap<String, Any>()

    override fun init() {
        val managerClass = findClassOrNull("com.android.server.ForceDarkAppListManager", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.ForceDarkAppListManager")
        val infoClass = findClassOrNull("com.android.server.DarkModeAppSettingsInfo", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.DarkModeAppSettingsInfo")

        val listMethods = managerClass.methodsNamed("getDarkModeAppList") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType.name == "com.miui.darkmode.DarkModeAppData" &&
                m.parameterTypes.size == 2 &&
                m.parameterTypes[0] == Long::class.javaPrimitiveType &&
                m.parameterTypes[1] == Int::class.javaPrimitiveType
        }
        val shouldShowMethods = managerClass.methodsNamed("shouldShowInSettings") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == Boolean::class.javaPrimitiveType &&
                m.parameterTypes.size == 1 &&
                m.parameterTypes[0] == ApplicationInfo::class.java
        }
        val settingsField = managerClass.fieldOrNull("mForceDarkAppSettings")
            ?.takeIf { f ->
                f.type == HashMap::class.java && !Modifier.isStatic(f.modifiers) && !Modifier.isFinal(f.modifiers)
            }
            ?: throw NoSuchFieldException("ForceDarkAppListManager.mForceDarkAppSettings non-final HashMap missing")

        if (listMethods.isEmpty() || shouldShowMethods.isEmpty()) {
            throw IllegalStateException("$tag: getDarkModeAppList or shouldShowInSettings missing")
        }

        val infoCtor = infoClass.getDeclaredConstructor()
        val setShowInSettings = infoClass.methodOrNull("setShowInSettings", Boolean::class.javaPrimitiveType!!)
            ?.takeIf { it.returnType == java.lang.Void.TYPE }
            ?: throw NoSuchMethodException("DarkModeAppSettingsInfo.setShowInSettings(Z)V")
        val setPackageName = infoClass.methodOrNull("setPackageName", String::class.java)
            ?.takeIf { it.returnType == java.lang.Void.TYPE }

        fun templateFor(packageName: String): Any? {
            if (!DarkModePolicy.isThirdPartyListCandidate(packageName)) return null
            templateCache[packageName]?.let { return it }
            val instance = infoCtor.newInstance()
            setShowInSettings.invoke(instance, true)
            setPackageName?.invoke(instance, packageName)
            if (templateCache.size < MAX_TEMPLATE_CACHE) {
                templateCache[packageName] = instance
            }
            return instance
        }

        for (m in shouldShowMethods) {
            safeBefore(m, label = "${tag}_shouldShowInSettings") { param ->
                val info = param.args.getOrNull(0) as? ApplicationInfo ?: return@safeBefore
                if (DarkModePolicy.shouldAllowThirdPartyApp(info.flags, info.uid)) {
                    param.setResultValue(true)
                }
            }
        }

        for (m in listMethods) {
            HookHelper.deoptimize(m)
            HookHelper.intercept(m) { chain ->
                val self = chain.thisObject
                @Suppress("UNCHECKED_CAST")
                val originalMap = if (self != null) {
                    runCatching { settingsField.get(self) as? HashMap<Any?, Any?> }.getOrNull()
                } else {
                    null
                }
                if (self == null || originalMap == null) {
                    chain.proceed()
                } else {
                    synchronized(swapLock) {
                        val view = DelegateSettingsHashMap(originalMap) { keyObj ->
                            (keyObj as? String)?.let(::templateFor)
                        }
                        var swapped = false
                        try {
                            try {
                                settingsField.set(self, view)
                                swapped = true
                            } catch (_: Throwable) {
                            }
                            chain.proceed()
                        } finally {
                            if (swapped) {
                                try {
                                    settingsField.set(self, originalMap)
                                } catch (_: Throwable) {
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private companion object {
        const val MAX_TEMPLATE_CACHE: Int = 512
    }
}

/** 禁用全局水印（参考 DisableMiuiWatermark，prefs 键 system_framework_disable_miui_watermark）。 */
class MiuiWatermarkHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.DISABLE_GLOBAL_WATERMARK

    override fun init() {
        val clazz = findClassOrNull("com.android.server.wm.MIUIWatermark", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.wm.MIUIWatermark")
        val methods = clazz.methodsNamed("drawIfNeeded") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == java.lang.Void.TYPE &&
                m.parameterCount == 0
        }
        if (methods.isEmpty()) {
            throw IllegalStateException("$tag: drawIfNeeded()V not found")
        }
        for (m in methods) {
            safeBefore(m, label = "${tag}_drawIfNeeded") { param ->
                param.setResultValue(null)
            }
        }
    }
}

/** 允许不受信任的触摸操作（参考 AllowUntrustedTouchForU，getTouchOcclusionMode 返回 int 2）。 */
class UntrustedTouchHook : BaseHook() {
    override val key: String = SystemServerExtraKeys.ALLOW_UNTRUSTED_TOUCH

    override fun init() {
        val clazz = findClassOrNull("com.android.server.wm.WindowState", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.wm.WindowState")
        val methods = clazz.methodsNamed("getTouchOcclusionMode") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == Int::class.javaPrimitiveType &&
                m.parameterCount == 0
        }
        if (methods.isEmpty()) {
            throw IllegalStateException("$tag: getTouchOcclusionMode()I not found")
        }
        for (m in methods) {
            safeAfter(m, label = "${tag}_getTouchOcclusionMode") { param ->
                param.result = TOUCH_OCCLUSION_UNRESTRICTED
            }
        }
    }

    private companion object {
        /** 参考 AllowUntrustedTouchForU 设置的 int 字面量 2（不受遮挡限制模式）。 */
        const val TOUCH_OCCLUSION_UNRESTRICTED: Int = 2
    }
}

/** system_server 显示与窗口相关开关集合。 */
class ServerDisplayWindowExtraLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("system")

    override fun onPackageLoaded(target: PackageTarget) {
        if (!target.isSystemServer) return
        if (HookPrefs.getBoolean(SystemServerExtraKeys.ALLOW_ALL_ROTATIONS, false)) {
            initHook(ScreenRotationHook(), true)
        }
        if (HookPrefs.getBoolean(SystemServerExtraKeys.FORCE_DARK_ALL_APPS, false)) {
            initHook(AllDarkModeHook(), true)
        }
        if (HookPrefs.getBoolean(SystemServerExtraKeys.DISABLE_GLOBAL_WATERMARK, false)) {
            initHook(MiuiWatermarkHook(), true)
        }
        if (HookPrefs.getBoolean(SystemServerExtraKeys.ALLOW_UNTRUSTED_TOUCH, false)) {
            initHook(UntrustedTouchHook(), true)
        }
        if (HookPrefs.getBoolean(SystemServerExtraKeys.ALLOW_SCREEN_CAPTURE, false)) {
            initHook(FlagSecureHook(), true)
        }
    }
}

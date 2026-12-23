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

import android.app.Instrumentation
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys as SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Modifier

/** 识别跳转目标组件（纯 Kotlin 数据，不依赖 Android 类，供 JVM 单测直接断言）。 */
internal data class BgmTargetComponent(
    val packageName: String,
    val className: String,
)

/** 听声辨曲跳转的纯解析与判定逻辑。 */
internal object BgmRedirectPolicy {
    const val ACTION_VIEW: String = "android.intent.action.VIEW"
    const val RADAR_SCHEME: String = "miui-music"
    const val RADAR_HOST: String = "radar"
    const val FLAG_ACTIVITY_NEW_TASK: Int = 0x10000000

    fun isRadarRequest(action: String?, scheme: String?, host: String?): Boolean =
        action == ACTION_VIEW &&
            scheme.equals(RADAR_SCHEME, ignoreCase = true) &&
            host.equals(RADAR_HOST, ignoreCase = true)

    /**
     * 解析 `pkg/.Cls` 或 `pkg/com.x.Y` 格式组件名。
     * 包名需合法非空且含 `/` 分隔符，类名支持 `.` 开头的相对类名展开，任何非法输入返回 null。
     */
    fun parseTargetComponent(raw: String?): BgmTargetComponent? {
        val text = raw?.trim() ?: return null
        if (text.isEmpty()) return null
        val slash = text.indexOf('/')
        if (slash <= 0 || slash != text.lastIndexOf('/')) return null

        val pkg = text.substring(0, slash)
        if (!isValidPackageName(pkg)) return null

        val clsPart = text.substring(slash + 1)
        if (clsPart.isEmpty()) return null

        val className: String = if (clsPart.startsWith('.')) {
            if (clsPart.length <= 1) return null
            pkg + clsPart
        } else {
            clsPart
        }
        if (!isValidClassName(className)) return null
        return BgmTargetComponent(pkg, className)
    }

    private fun isValidPackageName(pkg: String): Boolean {
        if (pkg.startsWith('.') || pkg.endsWith('.') || pkg.contains("..")) return false
        for (ch in pkg) {
            if (!(ch.isLetterOrDigit() || ch == '_' || ch == '.')) return false
        }
        return true
    }

    private fun isValidClassName(cls: String): Boolean {
        if (cls.startsWith('.') || cls.endsWith('.') || cls.contains("..")) return false
        for (ch in cls) {
            if (!(ch.isLetterOrDigit() || ch == '_' || ch == '.' || ch == '$')) return false
        }
        return true
    }

    /** 新 Intent 只保留原 flags 中的 FLAG_ACTIVITY_NEW_TASK，丢弃原 miui-music 深链数据 flags。 */
    fun redirectFlags(originalFlags: Int): Int = originalFlags and FLAG_ACTIVITY_NEW_TASK
}

/**
 * 听声辨曲组件跳转（TEXT 配置）：
 * 常驻注册，回调实时读取 [SecurityCenterExtraKeys.REDIRECT_BGM_COMPONENT]，空字符串或非目标 miui-music://radar 请求直接放行。
 */
class RedirectBgmRecognitionHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.REDIRECT_BGM_COMPONENT

    override fun init() {
        val activityResultClassName = "android.app.Instrumentation\$ActivityResult"
        val overloads = Instrumentation::class.java.declaredMethods.filter { method ->
            method.name == "execStartActivity" &&
                method.returnType.name == activityResultClassName &&
                !Modifier.isAbstract(method.modifiers) &&
                method.parameterTypes.contains(Intent::class.java) &&
                method.parameterTypes.contains(Context::class.java)
        }
        if (overloads.isEmpty()) {
            throw IllegalStateException("$tag: no execStartActivity overload found")
        }

        var mounted = 0
        for (method in overloads) {
            val intentIndex = method.parameterTypes.indexOf(Intent::class.java)
            val contextIndex = method.parameterTypes.indexOf(Context::class.java)
            if (intentIndex < 0 || contextIndex < 0) continue
            method.isAccessible = true
            safeBefore(method, "redirect_bgm_${method.parameterTypes.size}") { param ->
                val raw = HookPrefs.getString(SecurityCenterExtraKeys.REDIRECT_BGM_COMPONENT, "")?.trim().orEmpty()
                if (raw.isEmpty()) return@safeBefore

                val originalIntent = param.args.getOrNull(intentIndex) as? Intent ?: return@safeBefore
                val data = originalIntent.data
                if (!BgmRedirectPolicy.isRadarRequest(originalIntent.action, data?.scheme, data?.host)) {
                    return@safeBefore
                }

                val targetComp = BgmRedirectPolicy.parseTargetComponent(raw) ?: return@safeBefore
                val context = param.args.getOrNull(contextIndex) as? Context ?: return@safeBefore

                val newIntent = Intent()
                newIntent.setComponent(ComponentName(targetComp.packageName, targetComp.className))
                newIntent.flags = BgmRedirectPolicy.redirectFlags(originalIntent.flags)

                // 预检目标组件可解析，未安装或无法启动时保持原跳转（绝不硬编码网易云等特定包名）。
                val resolved = runCatching {
                    context.packageManager.resolveActivity(newIntent, PackageManager.ResolveInfoFlags.of(0L))
                }.getOrNull()
                if (resolved == null || resolved.activityInfo == null) return@safeBefore

                param.setArg(intentIndex, newIntent)
            }
            mounted++
        }
        if (mounted == 0) throw IllegalStateException("$tag: failed to mount execStartActivity")
    }
}

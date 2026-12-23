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

import android.app.Activity
import android.content.ContentResolver
import android.os.Bundle
import android.provider.Settings
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys as SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** 低电量弹窗/提示音设置读取覆盖纯逻辑（严格按返回类型区分 int / String）。 */
internal object LowBatteryDialogPolicy {
    const val DIALOG_DISABLED_KEY = "low_battery_dialog_disabled"
    const val SOUND_KEY = "low_battery_sound"

    /** 仅对 int 读取返回非 null int（1 禁用低电量弹窗），绝不向基本类型方法返回 null。 */
    fun intSettingOverride(key: String?): Int? =
        if (key == DIALOG_DISABLED_KEY) 1 else null

    /** 对 getString 读取 `low_battery_sound` 返回 true，由调用方跳过原方法并返回 null String。 */
    fun shouldNullSoundString(key: String?): Boolean = key == SOUND_KEY

    fun isIntGetMethod(returnType: Class<*>): Boolean =
        returnType == Int::class.javaPrimitiveType

    fun isStringGetMethod(returnType: Class<*>): Boolean =
        returnType == String::class.java
}

/**
 * 隐藏低电量警告弹窗与提示音（仅作用于当前手机管家进程的读取结果）。
 *
 * 当前 13.8.0 DEX 字节码核实：
 * - `Loh/v.R0()` 弹窗前调用 `Settings.System.getInt(cr, "low_battery_dialog_disabled", 0)`，
 *   结果 `== 1` 时直接跳到 `return-void` 不弹窗；
 * - `Loh/v.D0()` 调用 `Settings.System.getString(cr, "low_battery_sound")`，为 null 时
 *   `if-eqz` 跳过 `playLowBatterySound` 播放分支（不会 NPE）；`Loh/x.r` 用 `Settings.Global.getString`。
 */
class LowBatteryDialogHideHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SC_LOW_BATTERY_DIALOG_HIDE

    override fun init() {
        val cr = ContentResolver::class.java
        val str = String::class.java
        val intType = Int::class.javaPrimitiveType!!

        val intMethods = listOfNotNull(
            Settings.System::class.java.methodOrNull("getInt", cr, str),
            Settings.System::class.java.methodOrNull("getInt", cr, str, intType),
        )
        check(intMethods.size == 2 && intMethods.all { LowBatteryDialogPolicy.isIntGetMethod(it.returnType) }) {
            "$tag: Settings.System.getInt methods invalid"
        }

        val stringMethods = listOfNotNull(
            Settings.System::class.java.methodOrNull("getString", cr, str),
            Settings.Global::class.java.methodOrNull("getString", cr, str),
        )
        check(
            stringMethods.size == 2 &&
                stringMethods.all { LowBatteryDialogPolicy.isStringGetMethod(it.returnType) },
        ) { "$tag: Settings getString methods invalid" }

        for (method: Method in intMethods) {
            safeBefore(method, label = "low_batt_int_${method.declaringClass.name}_${method.parameterCount}") { param ->
                val key = param.args.getOrNull(1) as? String
                val override = LowBatteryDialogPolicy.intSettingOverride(key)
                if (override != null) param.setResultValue(override)
            }
        }
        for (method in stringMethods) {
            safeBefore(method, label = "low_batt_str_${method.declaringClass.name}") { param ->
                val key = param.args.getOrNull(1) as? String
                if (LowBatteryDialogPolicy.shouldNullSoundString(key)) {
                    param.setResultValue(null)
                }
            }
        }
    }
}

/**
 * SIM 卡安全保护验证成功后直接关闭成功提示页。
 *
 * `SuccessDialogActivity` 继承 `android.app.Activity`，`onCreate` 调用 `super.onCreate` 后
 * 创建并 `show` `AlertDialog`；`onDestroy` 对字段 `a` 做了 null 检查。这里 after `onCreate`
 * 调 `finish()`，确保 `Activity.onCreate` 已正常执行（不触发 SuperNotCalledException），
 * 并在首帧绘制前关闭页面，由 `onDestroy` 正常 dismiss 对话框。
 */
class SimlockSuccessFinishHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SC_SIMLOCK_SUCCESS_FINISH

    override fun init() {
        val cls = Class.forName(SIMLOCK_SUCCESS_ACTIVITY, false, target.classLoader)
        check(Activity::class.java.isAssignableFrom(cls)) { "$tag: target is not an Activity" }
        val onCreate = cls.getDeclaredMethod("onCreate", Bundle::class.java)
        check(onCreate.returnType == Void.TYPE && !Modifier.isAbstract(onCreate.modifiers)) {
            "$tag: onCreate signature invalid"
        }
        safeAfter(onCreate, label = "simlock_success_finish") { param ->
            (param.thisObject as? Activity)?.finish()
        }
    }

    private companion object {
        const val SIMLOCK_SUCCESS_ACTIVITY =
            "com.miui.simlock.activity.SuccessDialogActivity"
    }
}

/** 后台预览图模糊设置锁定判定纯逻辑。 */
internal object PrivacyBlurPolicy {
    const val BLUR_SETTING_KEY = "miui_recents_privacy_thumbnail_blur"
    const val SETTINGS_ACTIVITY_CLASS =
        "com.miui.permcenter.privacyblur.PrivacyThumbnailBlurSettings"

    fun isFromSettingsActivityFrame(
        className: String,
        settingsClassName: String = SETTINGS_ACTIVITY_CLASS,
    ): Boolean =
        className == settingsClassName || className.startsWith("$settingsClassName$")

    /** 非设置页手动操作引起的 `miui_recents_privacy_thumbnail_blur` 写入返回 true（拦截）。 */
    fun shouldBlockWrite(settingKey: String?, stackClassNames: List<String>): Boolean {
        if (settingKey != BLUR_SETTING_KEY) return false
        return stackClassNames.take(MAX_STACK_FRAMES).none { isFromSettingsActivityFrame(it) }
    }

    private const val MAX_STACK_FRAMES = 100
}

/**
 * 锁定后台预览图模糊设置不被系统自动重置，同时保留用户在模糊设置页手动开关。
 *
 * 当前 13.8.0 核实：`ThumbnailBlurUtils.d/e` 及页面开关均写
 * `Settings.System` 的 `"miui_recents_privacy_thumbnail_blur"`；参考以
 * `it.className == "PrivacyThumbnailBlurSettings"`（简单名比全限定栈帧名）导致永不命中，
 * 把用户手动设置也一并拦截。这里直接守卫 `Settings.System.putString` 的精确 key，并以完整类名
 * （含其内部类/合成类前缀 `SettingsClass$`）判断调用栈是否来自模糊设置页，返回 `true`（boolean 成功）
 * 跳过外部重置写入。
 */
class PrivacyBlurLockHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.SC_PRIVACY_BLUR_LOCK

    override fun init() {
        val putString = Settings.System::class.java.methodOrNull(
            "putString",
            ContentResolver::class.java,
            String::class.java,
            String::class.java,
        ) ?: throw IllegalStateException("$tag: Settings.System.putString missing")
        check(
            putString.returnType == Boolean::class.javaPrimitiveType &&
                !Modifier.isAbstract(putString.modifiers),
        ) { "$tag: putString return type invalid" }

        safeBefore(putString, label = "privacy_blur_lock") { param ->
            val key = param.args.getOrNull(1) as? String ?: return@safeBefore
            if (key != PrivacyBlurPolicy.BLUR_SETTING_KEY) return@safeBefore
            val stackNames = Thread.currentThread().stackTrace.map { it.className }
            if (PrivacyBlurPolicy.shouldBlockWrite(key, stackNames)) {
                param.setResultValue(true)
            }
        }
    }
}

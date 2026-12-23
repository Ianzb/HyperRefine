/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.settings

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.notification.NotificationKeys
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object NotificationPrefsPolicy {
    /** 本 ROM 通知设置中角标与锁屏通知键同时存在 badge / setting_badge 两种历史命名，一并覆盖。 */
    val ALWAYS_VISIBLE_KEYS: Set<String> = setOf("badge", "setting_badge", "allow_keyguard")
    const val IMPORTANCE_KEY: String = "importance"

    /**
     * badge / setting_badge / allow_keyguard 始终强制可见；
     * importance 仅在 HyperRefine 自带通知重要性功能未开启时才强制可见，绝不覆盖其监听器。
     */
    fun shouldRestoreVisibility(key: String?, hrImportanceEnabled: Boolean): Boolean = when (key) {
        in ALWAYS_VISIBLE_KEYS -> true
        IMPORTANCE_KEY -> !hrImportanceEnabled
        else -> false
    }
}

/** 相关功能：通知更多设置项可见性恢复（不动 OnPreferenceChangeListener，不碰 SystemUI）。 */
class MoreNotificationPrefsHook : BaseHook() {
    override val key: String = SettingsExtraKeys.MORE_NOTIFICATION_PREFS

    override fun init() {
        val loader = target.classLoader
        val prefClass = findClassOrNull("androidx.preference.Preference", loader)
            ?: throw ClassNotFoundException("androidx.preference.Preference")
        val baseSettingsClass = findClassOrNull(
            "com.android.settings.notification.BaseNotificationSettings",
            loader,
        ) ?: throw ClassNotFoundException("com.android.settings.notification.BaseNotificationSettings")

        val booleanPrimitive = Boolean::class.javaPrimitiveType ?: error("boolean primitive missing")
        val setPrefVisible: Method = baseSettingsClass.methodOrNull(
            "setPrefVisible",
            prefClass,
            booleanPrimitive,
        ) ?: throw NoSuchMethodException("setPrefVisible(Preference, boolean)")
        check(
            setPrefVisible.parameterTypes.size == 2 &&
                setPrefVisible.returnType == Void.TYPE &&
                !Modifier.isStatic(setPrefVisible.modifiers) &&
                !Modifier.isAbstract(setPrefVisible.modifiers),
        ) { "unexpected setPrefVisible signature" }

        val getKeyMethod: Method = prefClass.methodOrNull("getKey")
            ?: throw NoSuchMethodException("Preference.getKey")
        check(getKeyMethod.parameterTypes.isEmpty() && getKeyMethod.returnType == String::class.java) {
            "unexpected Preference.getKey signature"
        }

        val setVisibleMethod: Method = prefClass.methodOrNull("setVisible", booleanPrimitive)
            ?: throw NoSuchMethodException("Preference.setVisible")
        check(
            setVisibleMethod.parameterTypes.size == 1 &&
                setVisibleMethod.returnType == Void.TYPE,
        ) { "unexpected Preference.setVisible signature" }

        safeBefore(setPrefVisible, label = "before") { param ->
            val pref = param.args.getOrNull(0) ?: return@safeBefore
            val key = getKeyMethod.invoke(pref) as? String
            val hrImportance = HookPrefs.getBoolean(NotificationKeys.IMPORTANCE, false)
            if (NotificationPrefsPolicy.shouldRestoreVisibility(key, hrImportance)) {
                param.setArg(1, true)
            }
        }

        safeAfter(setPrefVisible, label = "after") { param ->
            val pref = param.args.getOrNull(0) ?: return@safeAfter
            val key = getKeyMethod.invoke(pref) as? String
            val hrImportance = HookPrefs.getBoolean(NotificationKeys.IMPORTANCE, false)
            if (NotificationPrefsPolicy.shouldRestoreVisibility(key, hrImportance)) {
                setVisibleMethod.invoke(pref, true)
            }
        }
    }
}

/** 相关功能 独立 Load，Hook 仍只作用于 `com.android.settings`。 */
class MoreNotificationPrefsLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("com.android.settings")

    override fun onPackageLoaded(target: PackageTarget) {
        if (target.packageName != "com.android.settings" || target.isSystemServer) return
        initHook(
            MoreNotificationPrefsHook(),
            HookPrefs.getBoolean(SettingsExtraKeys.MORE_NOTIFICATION_PREFS, false),
        )
    }
}

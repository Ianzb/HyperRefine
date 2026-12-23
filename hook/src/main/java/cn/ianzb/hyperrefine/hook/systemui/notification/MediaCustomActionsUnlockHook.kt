/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.systemui.notification

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import java.lang.reflect.Field
import java.lang.reflect.Modifier

internal object MediaCustomActionsPolicy {
    fun canSwapLists(enabled: Boolean, managerAvailable: Boolean, cloudListAvailable: Boolean): Boolean =
        enabled && managerAvailable && cloudListAvailable
}

/** 解除媒体卡片自定义动作应用限制：单次 invoke 窗口内换非 final 云名单为空表，finally 原样恢复。 */
class MediaCustomActionsUnlockHook : BaseHook() {
    override val key: String = NotificationExtraKeys.MEDIA_CUSTOM_ACTIONS_UNLOCK

    private class SwapWindow(
        val manager: Any,
        val originalCloudList: Any,
        val originalDisableCloud: Boolean,
    )

    override fun init() {
        val loader = target.classLoader
        val managerClass = findClassOrNull(
            "com.miui.systemui.notification.NotificationSettingsManager",
            loader,
        ) ?: throw IllegalStateException("NotificationSettingsManager not found")
        val lambdaClass = findClassOrNull(
            "com.android.systemui.media.controls.domain.pipeline.MediaActionsKt\$\$ExternalSyntheticLambda0",
            loader,
        ) ?: throw IllegalStateException("MediaActionsKt synthetic lambda 0 not found")

        val sInstanceField = managerClass.fieldOrNull("sINSTANCE")
            ?: throw IllegalStateException("sINSTANCE field not found")
        require(Modifier.isStatic(sInstanceField.modifiers) && managerClass.isAssignableFrom(sInstanceField.type)) {
            "sINSTANCE field modifiers mismatch"
        }

        val cloudListField = managerClass.fieldOrNull("mHiddenCustomActionsList")
            ?: throw IllegalStateException("mHiddenCustomActionsList field not found")
        require(
            List::class.java.isAssignableFrom(cloudListField.type) &&
                !Modifier.isFinal(cloudListField.modifiers) &&
                !Modifier.isStatic(cloudListField.modifiers)
        ) { "mHiddenCustomActionsList is not mutable-reference instance List field" }

        val disableCloudField = managerClass.fieldOrNull("mDisableCloudData")
            ?: throw IllegalStateException("mDisableCloudData field not found")
        require(
            disableCloudField.type == Boolean::class.javaPrimitiveType &&
                !Modifier.isFinal(disableCloudField.modifiers) &&
                !Modifier.isStatic(disableCloudField.modifiers)
        ) { "mDisableCloudData is not non-final boolean" }

        // 本地名单字段为 public final 且来自 Arrays.asList：只校验类型存在，绝不写该字段、也不 clear 原列表。
        val localListField = managerClass.fieldOrNull("mHiddenCustomActionsListLocal")
            ?: throw IllegalStateException("mHiddenCustomActionsListLocal field not found")
        require(List::class.java.isAssignableFrom(localListField.type)) {
            "mHiddenCustomActionsListLocal is not List"
        }

        val pkgField = lambdaClass.fieldOrNull("f\$1")
        require(pkgField != null && pkgField.type == String::class.java) { "Lambda f\$1 packageName field missing" }

        val invokeMethod = lambdaClass.methodOrNull("invoke", Any::class.java)
            ?: throw IllegalStateException("MediaActions lambda invoke(Object) not found")
        require(
            invokeMethod.returnType != Void.TYPE &&
                invokeMethod.parameterTypes.size == 1 &&
                !Modifier.isStatic(invokeMethod.modifiers)
        ) { "MediaActions lambda invoke signature mismatch" }

        HookHelper.deoptimize(invokeMethod)
        HookHelper.intercept(invokeMethod) { chain ->
            val window = try {
                openSwapWindow(sInstanceField, cloudListField, disableCloudField)
            } catch (_: Throwable) {
                null
            }
            if (window == null) {
                chain.proceed()
            } else {
                try {
                    chain.proceed()
                } finally {
                    // 无论原方法正常返回还是抛异常都恢复原字段引用，且只调用一次 proceed。
                    try {
                        cloudListField.set(window.manager, window.originalCloudList)
                    } catch (_: Throwable) {
                        // 恢复异常不覆盖原方法行为。
                    }
                    try {
                        disableCloudField.setBoolean(window.manager, window.originalDisableCloud)
                    } catch (_: Throwable) {
                        // 恢复异常不覆盖原方法行为。
                    }
                }
            }
        }
    }

    private fun openSwapWindow(
        sInstanceField: Field,
        cloudListField: Field,
        disableCloudField: Field,
    ): SwapWindow? {
        val enabled = HookPrefs.getBoolean(NotificationExtraKeys.MEDIA_CUSTOM_ACTIONS_UNLOCK, false)
        val manager = sInstanceField.get(null)
        val originalCloud = manager?.let { cloudListField.get(it) }
        if (!MediaCustomActionsPolicy.canSwapLists(enabled, manager != null, originalCloud != null)) return null
        val mgr = manager ?: return null
        val cloudBackup = originalCloud ?: return null
        val disableBackup = disableCloudField.getBoolean(mgr)

        var cloudSwapped = false
        try {
            cloudListField.set(mgr, ArrayList<Any>())
            cloudSwapped = true
            // invoke 在 mDisableCloudData=false 时读取 mHiddenCustomActionsList 做 contains 判断。
            disableCloudField.setBoolean(mgr, false)
        } catch (t: Throwable) {
            if (cloudSwapped) {
                try {
                    cloudListField.set(mgr, cloudBackup)
                } catch (_: Throwable) {
                    // 回滚尽力而为，随后由外层捕获返回未换窗。
                }
            }
            throw t
        }
        return SwapWindow(mgr, cloudBackup, disableBackup)
    }
}

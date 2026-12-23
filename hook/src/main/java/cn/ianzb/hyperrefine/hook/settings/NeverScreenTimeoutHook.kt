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

import android.app.admin.DevicePolicyManager
import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Modifier

internal object NeverTimeoutPolicy {
    const val NEVER_TIMEOUT_VALUE_MS: Long = Int.MAX_VALUE.toLong()

    /** 与参考 hasNeverEntry 完全一致：列表对齐、全为正且不超过 Int.MAX_VALUE 的数值且「永不」恰好一项。 */
    fun hasNeverTimeoutEntry(
        entries: List<CharSequence?>?,
        values: List<CharSequence?>?,
    ): Boolean {
        if (entries == null || values == null || entries.size != values.size) return false
        var neverCount = 0
        for (i in entries.indices) {
            if (entries[i] == null) return false
            val value = values[i] ?: return false
            val timeout = value.toString().toLongOrNull() ?: return false
            if (timeout <= 0L || timeout > NEVER_TIMEOUT_VALUE_MS) return false
            if (timeout == NEVER_TIMEOUT_VALUE_MS) neverCount++
        }
        return neverCount == 1
    }
}

/** 相关功能：睡眠/锁屏超时下拉保留「永不」（Int.MAX_VALUE）选项。 */
class NeverScreenTimeoutHook : BaseHook() {
    override val key: String = SettingsExtraKeys.NEVER_SCREEN_TIMEOUT

    override fun init() {
        val loader = target.classLoader
        val cls = findClassOrNull("com.android.settings.KeyguardTimeoutDropDownPreference", loader)
            ?: throw ClassNotFoundException(
                "com.android.settings.KeyguardTimeoutDropDownPreference",
            )
        val booleanPrimitive = Boolean::class.javaPrimitiveType ?: error("boolean primitive missing")

        val disableMethod = cls.methodOrNull("disableUnusableTimeouts")
            ?: throw NoSuchMethodException("disableUnusableTimeouts")
        check(
            disableMethod.parameterTypes.isEmpty() &&
                disableMethod.returnType == Void.TYPE &&
                !Modifier.isStatic(disableMethod.modifiers) &&
                !Modifier.isAbstract(disableMethod.modifiers),
        ) { "unexpected disableUnusableTimeouts signature" }

        val updateDisableMethod = cls.methodOrNull("updateDisableState", booleanPrimitive)
            ?: throw NoSuchMethodException("updateDisableState(boolean)")
        check(
            updateDisableMethod.parameterTypes.size == 1 &&
                updateDisableMethod.parameterTypes[0] == booleanPrimitive &&
                updateDisableMethod.returnType == Void.TYPE &&
                !Modifier.isStatic(updateDisableMethod.modifiers) &&
                !Modifier.isAbstract(updateDisableMethod.modifiers),
        ) { "unexpected updateDisableState signature" }

        val mContextField = cls.fieldOrNull("mContext")
            ?: throw NoSuchFieldException("mContext")
        check(Context::class.java.isAssignableFrom(mContextField.type)) { "unexpected mContext type" }

        val entriesMethod = cls.methodOrNull("getEntries")
            ?: throw NoSuchMethodException("getEntries")
        check(entriesMethod.parameterTypes.isEmpty() && entriesMethod.returnType.isArray) {
            "unexpected getEntries signature"
        }

        val valuesMethod = cls.methodOrNull("getEntryValues")
            ?: throw NoSuchMethodException("getEntryValues")
        check(valuesMethod.parameterTypes.isEmpty() && valuesMethod.returnType.isArray) {
            "unexpected getEntryValues signature"
        }

        // 已用字节码核对 updateDisableState(boolean) 方向：
        // 传 true 表示“按 no_config_screen_timeout 管理限制更新禁用态”（无限制时清除管理禁用）。
        safeBefore(disableMethod, label = "hook") { param ->
            val self = param.thisObject ?: return@safeBefore
            val context = mContextField.get(self) as? Context ?: return@safeBefore
            val service = context.getSystemService(Context.DEVICE_POLICY_SERVICE)
            if (service != null && service !is DevicePolicyManager) return@safeBefore
            if (service is DevicePolicyManager && service.getMaximumTimeToLock(null) != 0L) {
                return@safeBefore
            }

            val entriesArr = entriesMethod.invoke(self) as? Array<*> ?: return@safeBefore
            val valuesArr = valuesMethod.invoke(self) as? Array<*> ?: return@safeBefore
            val entries = entriesArr.map { it as? CharSequence }
            val values = valuesArr.map { it as? CharSequence }
            if (!NeverTimeoutPolicy.hasNeverTimeoutEntry(entries, values)) return@safeBefore

            updateDisableMethod.invoke(self, true)
            param.setResultValue(null)
        }
    }
}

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

import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.util.ArrayMap
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.securitycenter.SecurityCenterExtraKeys as SecurityCenterExtraKeys
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import java.lang.reflect.Modifier

/** 系统应用限制放宽纯位运算与条件判定。 */
internal object AppRestrictPolicy {
    const val FLAG_SYSTEM_MASK: Int = 0x1
    const val TARGET_QUERY_FLAGS: Int = 128
    const val TARGET_USER_ID: Int = 0

    fun relaxFlags(currentFlags: Int, queryFlags: Int, userId: Int): Int =
        if (queryFlags == TARGET_QUERY_FLAGS && userId == TARGET_USER_ID) {
            currentFlags and FLAG_SYSTEM_MASK.inv()
        } else {
            currentFlags
        }

    fun shouldRelaxQuery(queryFlags: Int, userId: Int): Boolean =
        queryFlags == TARGET_QUERY_FLAGS && userId == TARGET_USER_ID

    fun isAppInfoQueryMethod(
        returnType: Class<*>,
        paramTypes: Array<Class<*>>,
        expectedReturnType: Class<*>,
        expectedTypes: Array<Class<*>>,
    ): Boolean =
        returnType == expectedReturnType &&
            paramTypes.contentEquals(expectedTypes)

    fun isWritableBooleanField(modifiers: Int, fieldType: Class<*>): Boolean =
        fieldType == Boolean::class.javaPrimitiveType &&
            !Modifier.isFinal(modifiers) &&
            !Modifier.isStatic(modifiers)
}

/**
 * 放宽系统应用联网与省电限制（仅在手机管家进程内存中生效）。
 *
 * 当前 13.8.0 DEX 核实：
 * 1. `AppManageUtils.t(Object, PackageManager, String, int flags, int userId): ApplicationInfo`
 *    内部反射调用 `getApplicationInfoAsUser(String, int, int)`，v8/v9 分别装箱第 3/4 个 int 参数；
 *    对 `flags == 128 && userId == 0` 的查询结果清除 `ApplicationInfo.FLAG_SYSTEM` 位（仅改副本字段）。
 * 2. `ShowAppDetailFragment.initFirewallData()` 读取字段 `mAppInfo`（`AppInfo.isSystemApp:Z` public 非 final）；
 *    在调用前把 `isSystemApp` 置 false。
 * 3. `FirewallService.setSystemAppWifiRuleAllow(ArrayMap)` 会把系统应用被设为 Restrict 的 WiFi 规则强制重置为 Allow；
 *    跳过该方法保留用户对系统应用的 WiFi 限制规则。
 */
class AppRestrictRelaxHook : BaseHook() {

    override val key: String = SecurityCenterExtraKeys.APP_RESTRICT_RELAX

    override fun init() {
        val loader = target.classLoader

        val utilsClass = Class.forName(APP_MANAGE_UTILS_CLASS, false, loader)
        val expectedQueryParams = arrayOf(
            Any::class.java,
            PackageManager::class.java,
            String::class.java,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
        )
        val queryMethod = utilsClass.declaredMethods
            .filter {
                Modifier.isStatic(it.modifiers) &&
                    AppRestrictPolicy.isAppInfoQueryMethod(
                        it.returnType,
                        it.parameterTypes,
                        ApplicationInfo::class.java,
                        expectedQueryParams,
                    )
            }
            .singleOrNull()
            ?: throw IllegalStateException("$tag: AppManageUtils.t query method not unique")

        val detailFragmentClass = Class.forName(SHOW_APP_DETAIL_FRAGMENT_CLASS, false, loader)
        val initFirewall = detailFragmentClass.getDeclaredMethod("initFirewallData")
        check(initFirewall.returnType == Void.TYPE && !Modifier.isAbstract(initFirewall.modifiers)) {
            "$tag: initFirewallData invalid signature"
        }
        val appInfoField = detailFragmentClass.fieldOrNull(M_APP_INFO_FIELD)
            ?.takeIf { !Modifier.isStatic(it.modifiers) }
            ?: throw IllegalStateException("$tag: mAppInfo field missing")
        val isSystemAppField = appInfoField.type.fieldOrNull(IS_SYSTEM_APP_FIELD)
            ?.takeIf { AppRestrictPolicy.isWritableBooleanField(it.modifiers, it.type) }
            ?: throw IllegalStateException("$tag: isSystemApp field not writable boolean")
        check(isSystemAppField.declaringClass == appInfoField.type) {
            "$tag: isSystemApp field declaring class mismatch"
        }

        val firewallServiceClass = Class.forName(FIREWALL_SERVICE_CLASS, false, loader)
        val setAllowMethod = firewallServiceClass.getDeclaredMethod(
            SET_WIFI_ALLOW_METHOD,
            ArrayMap::class.java,
        )
        check(
            setAllowMethod.returnType == Void.TYPE &&
                setAllowMethod.parameterTypes.contentEquals(arrayOf(ArrayMap::class.java)),
        ) { "$tag: setSystemAppWifiRuleAllow signature mismatch" }

        safeAfter(queryMethod, label = "app_restrict_query") { param ->
            val queryFlags = param.args.getOrNull(3) as? Int ?: return@safeAfter
            val userId = param.args.getOrNull(4) as? Int ?: return@safeAfter
            val info = param.result as? ApplicationInfo ?: return@safeAfter
            info.flags = AppRestrictPolicy.relaxFlags(info.flags, queryFlags, userId)
        }
        safeBefore(initFirewall, label = "app_restrict_detail") { param ->
            val fragment = param.thisObject ?: return@safeBefore
            val infoObj = appInfoField.get(fragment) ?: return@safeBefore
            isSystemAppField.setBoolean(infoObj, false)
        }
        safeBefore(setAllowMethod, label = "app_restrict_firewall") { param ->
            param.setResultValue(null)
        }
    }

    private companion object {
        const val APP_MANAGE_UTILS_CLASS = "com.miui.appmanager.AppManageUtils"
        const val SHOW_APP_DETAIL_FRAGMENT_CLASS =
            "com.miui.networkassistant.ui.fragment.ShowAppDetailFragment"
        const val FIREWALL_SERVICE_CLASS =
            "com.miui.networkassistant.service.FirewallService"
        const val M_APP_INFO_FIELD = "mAppInfo"
        const val IS_SYSTEM_APP_FIELD = "isSystemApp"
        const val SET_WIFI_ALLOW_METHOD = "setSystemAppWifiRuleAllow"
    }
}

/*
 * Adapted from HyperCeiler (https://github.com/ReChronoRain/HyperCeiler)
 * Copyright (C) 2023-2026 HyperCeiler Contributions
 *
 * This program is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Affero General Public License as
 * published by the Free Software Foundation, either version 3 of the
 * License.
 */
package cn.ianzb.hyperrefine.hook.powerkeeper

import android.content.Context
import android.os.Bundle
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** GMS Doze 白名单合并纯函数（返回新 ArrayList 副本，绝不原地修改宿主原列表）。 */
internal object PowerKeeperGmsDozePolicy {
    fun mergeWhitelist(current: List<*>?, targetPackage: String): ArrayList<Any?> {
        val merged = ArrayList<Any?>()
        if (current != null) {
            merged.addAll(current)
        }
        if (targetPackage.isNotBlank() && !merged.contains(targetPackage)) {
            merged.add(targetPackage)
        }
        return merged
    }
}

/**
 * GMS 联网 Doze 修复 —— powerkeeper 侧半边。
 *
 * 已在当前 `powerkeeper` DEX 精确核对：
 * - `com.miui.powerkeeper.provider.GlobalFeatureConfigureHelper.getDozeWhiteListApps(Context)List`
 *   与 `getDozeWhiteListApps(Bundle)List` 均为 `public static` 且返回 `Ljava/util/List;`；
 *   `Context` 重载内部转调 `Bundle` 重载，因采用幂等「副本含 GMS 则不重复追加」，两层 after 叠加安全。
 * - 参考旧死分支已核实不存在于当前 powerkeeper DEX：`NetdExecutor.initGmsChain` 不存在
 *   （仅剩 `setGmsDnsBlockerState(I,Z)V`，语义未确认不挂），`GmsObserver` 的
 *   `updateGmsNetWork`/`updateGmsAlarm`/`updateGoogleReletivesWakelock` 3 个方法名也全部不存在，复刻剔除。
 * - 类在 powerkeeper 主 DEX 内（非 system_server），Load 只在 `MASTER && POWERKEEPER` 开启时注册。
 */
class GmsDozePowerKeeperHook : BaseHook() {

    override val key: String = GmsDozeFixKeys.POWERKEEPER

    override fun init() {
        val helperClass = findClassOrNull(HELPER_CLASS, target.classLoader)
            ?: runCatching { Class.forName(HELPER_CLASS, false, null) }.getOrNull()
            ?: throw IllegalStateException("$tag: GlobalFeatureConfigureHelper not found")

        val candidates = listOf(
            helperClass.methodOrNull("getDozeWhiteListApps", Context::class.java)
                ?.takeIf { isValidWhiteListMethod(it, Context::class.java, helperClass) },
            helperClass.methodOrNull("getDozeWhiteListApps", Bundle::class.java)
                ?.takeIf { isValidWhiteListMethod(it, Bundle::class.java, helperClass) },
        ).filterNotNull()

        var mountedCount = 0
        candidates.forEachIndexed { index, method ->
            runCatching {
                safeAfter(method, label = "gms_doze_whitelist_$index") { param ->
                    if (GmsDozeFixKeys.isPowerKeeperEnabled()) {
                        val current = param.result as? List<*>
                        param.result = PowerKeeperGmsDozePolicy.mergeWhitelist(current, GmsDozeFixKeys.TARGET_GMS)
                    }
                }
                mountedCount++
            }.onFailure { HookHelper.log("$tag: hook getDozeWhiteListApps failed", it) }
        }

        if (mountedCount == 0) {
            throw IllegalStateException("$tag: no valid getDozeWhiteListApps overload mounted")
        }
    }

    private fun isValidWhiteListMethod(
        method: Method,
        expectedParam: Class<*>,
        owner: Class<*>,
    ): Boolean =
        method.declaringClass == owner &&
            method.parameterTypes.contentEquals(arrayOf(expectedParam)) &&
            List::class.java.isAssignableFrom(method.returnType) &&
            !Modifier.isAbstract(method.modifiers)

    private companion object {
        const val HELPER_CLASS = "com.miui.powerkeeper.provider.GlobalFeatureConfigureHelper"
    }
}

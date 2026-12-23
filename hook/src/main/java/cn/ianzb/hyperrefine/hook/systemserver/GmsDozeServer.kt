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

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.powerkeeper.GmsDozeFixKeys
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.fieldOrNull
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/** GMS Doze 放行的纯判定逻辑（仅操作 String/Int/List，不调用 Android 方法，供 JVM 单测）。 */
internal object ServerGmsDozePolicy {
    private const val ACTION_C2DM_PREFIX = "com.google.android.c2dm"
    private const val ACTION_GMS_GCM_PREFIX = "com.google.android.gms.gcm"
    private const val GMS_PERSISTENT_PACKAGE = "com.google.android.gms.persistent"
    private const val INTENT_CLASS_NAME = "android.content.Intent"

    /** 参考 cnDeferBroadcast 集合：GCM 连接/重连/心跳相关 action。 */
    val GMS_DEFER_ACTIONS: Set<String> = setOf(
        "com.google.android.intent.action.GCM_RECONNECT",
        "com.google.android.gcm.DISCONNECTED",
        "com.google.android.gcm.CONNECTED",
        "com.google.android.gms.gcm.HEARTBEAT_ALARM",
    )

    fun isGmsPackage(pkg: String?, gmsPackage: String = GmsDozeFixKeys.TARGET_GMS): Boolean =
        pkg != null && (pkg == gmsPackage || pkg == GMS_PERSISTENT_PACKAGE)

    fun isFcmAction(action: String?): Boolean =
        !action.isNullOrEmpty() && action.startsWith(ACTION_C2DM_PREFIX)

    /** GMS/FCM 相关判定：目标包为 GMS（或 .persistent），或 action 属于 C2DM/GCM 心跳集合。 */
    fun isGmsRelatedIntent(pkg: String?, action: String?): Boolean =
        isGmsPackage(pkg) || isFcmAction(action) ||
            (!action.isNullOrEmpty() && (action.startsWith(ACTION_GMS_GCM_PREFIX) || action in GMS_DEFER_ACTIONS))

    /** Greeze `isAllowBroadcast` 放行条件：GMS 发出的 FCM，或发往 GMS 的 FCM/GCM 心跳 action。 */
    fun shouldAllowGreezeBroadcast(callerPkg: String?, calleePkg: String?, action: String?): Boolean {
        if (action.isNullOrEmpty()) return false
        val callerGms = isGmsPackage(callerPkg)
        val calleeGms = isGmsPackage(calleePkg)
        return (callerGms && isFcmAction(action)) ||
            (calleeGms && (isFcmAction(action) || action in GMS_DEFER_ACTIONS))
    }

    /** 广播延迟跳过（`deferBroadcastForMiui` / `DomesticPolicyManager.deferBroadcast`）：仅 FCM 与 GCM 心跳 action。 */
    fun shouldSkipBroadcastDefer(action: String?): Boolean =
        isFcmAction(action) || (!action.isNullOrEmpty() && action in GMS_DEFER_ACTIONS)

    /** 临时电源豁免判定：调用方属于 GMS 且为 FCM 广播。 */
    fun shouldExemptTemporaryPush(callerPkg: String?, action: String?): Boolean =
        isGmsPackage(callerPkg) && isFcmAction(action)

    fun shouldAppendGmsToWhitelist(flags: Int): Boolean = (flags and 1) != 0

    /** 白名单合并：返回新 ArrayList 副本，不修改宿主原列表（兼容不可变 List），按 flags 决定是否追加 GMS。 */
    fun mergeWhitelist(
        original: List<String>?,
        flags: Int,
        gmsPackage: String = GmsDozeFixKeys.TARGET_GMS,
    ): List<String> {
        val merged = ArrayList<String>()
        if (original != null) {
            for (item in original) {
                if (item !in merged) merged.add(item)
            }
        }
        if (shouldAppendGmsToWhitelist(flags)) {
            if (gmsPackage !in merged) merged.add(gmsPackage)
            val persistent = "$gmsPackage.persistent"
            if (persistent !in merged) merged.add(persistent)
        }
        return merged
    }

    /** 按参数类型全限定名定位第一个 Intent 参数下标，找不到返回 -1（绝不写死下标）。 */
    fun intentIndexOfTypeNames(names: List<String>): Int = names.indexOf(INTENT_CLASS_NAME)
}

/**
 * 相关功能 GMS 联网 Doze 修复（system_server 侧 GmsDozeFixKeys.SERVER）。
 *
 * 已按当前 DEX 逐方法核对并收窄（普通应用广播/网络/白名单逻辑一律不动）：
 * - `GreezeManagerService.isAllowBroadcast(I,String,I,String,String)Z`：仅 GMS FCM 与发往 GMS 的心跳 action 放行；
 * - `GreezeManagerService.deferBroadcastForMiui(String)Z` 与 `DomesticPolicyManager.deferBroadcast(String)Z`：
 *   仅 GMS/FCM action 返回 false 不延迟（参考 `DomesticPolicyManager.deferBroadcast` 全量返回 false 已收窄）；
 * - `GreezeManagerService.triggerGMSLimitAction()V`（当前为无参 `()V`）配非 final 实例字段 `mGmsLimitEnabled=false`
 *   （字节码确认 `mGmsLimitEnabled=true` 才会执行 `triggerQuickFreeze`，置 false 使其直接早退跳过 GMS 限制）；
 * - `ProcessPolicy.getWhiteList(int)List`（位于 miui-services）：flags 含 1 时返回追加 GMS 的新副本列表；
 * - `BroadcastQueueModernStubImpl.checkApplicationAutoStart(BroadcastQueue, BroadcastRecord, ResolveInfo)Z`：
 *   仅 GMS 发出 FCM 广播时返回 true 允许自启；
 * - `ActivityManagerService.broadcastIntentWithFeature`（当前实测为 16 参而非参考的 17 参，按类型动态定位 Intent 下标）：
 *   调用方包名通过 `getRecordForAppLOSP(IApplicationThread)` + `ProcessRecord.info` 解析（arg1 是 callingFeatureId 非包名），
 *   仅对 GMS 的 FCM 广播用反射调 `PowerExemptionManager`（隐藏系统类，不直接 import）临时豁免 2000ms，并在
 *   `try/finally` 中临时加 `FLAG_INCLUDE_STOPPED_PACKAGES` 后恢复原 flags。所有跨 binder/反射调用包 runCatching。
 *
 * 参考中 `ListAppsManager.mSystemBlackList` / `mUseDataWhiteList` 与 `AwareResourceControl` 字符串黑名单字段名
 * 在当前 DEX 不存在或类型不符（属参考死锚点），按任务规则跳过不挂。
 */
class GmsDozeServerHook : BaseHook() {
    override val key: String = GmsDozeFixKeys.SERVER

    @Volatile
    private var powerExemptionManagerInstance: Any? = null

    override fun init() {
        var mountedGroups = 0

        runCatching { hookGreezeManager() }.onSuccess { mountedGroups++ }
            .onFailure { HookHelper.log("$tag: GreezeManagerService hooks skipped", it) }

        runCatching { hookDomesticPolicy() }.onSuccess { mountedGroups++ }
            .onFailure { HookHelper.log("$tag: DomesticPolicyManager hooks skipped", it) }

        runCatching { hookProcessPolicyWhitelist() }.onSuccess { mountedGroups++ }
            .onFailure { HookHelper.log("$tag: ProcessPolicy.getWhiteList skipped", it) }

        runCatching { hookBroadcastAutoStart() }.onSuccess { mountedGroups++ }
            .onFailure { HookHelper.log("$tag: checkApplicationAutoStart skipped", it) }

        runCatching { hookAmsBroadcastExemption() }.onSuccess { mountedGroups++ }
            .onFailure { HookHelper.log("$tag: broadcastIntentWithFeature skipped", it) }

        if (mountedGroups == 0) {
            throw IllegalStateException("$tag: no verified GMS Doze groups could be installed")
        }
        HookHelper.log("$tag: installed $mountedGroups GMS Doze hook groups")
    }

    private fun hookGreezeManager() {
        val clazz = findClassOrNull("com.miui.server.greeze.GreezeManagerService", target.classLoader)
            ?: throw ClassNotFoundException("com.miui.server.greeze.GreezeManagerService")
        val intCls = Int::class.javaPrimitiveType!!
        val booleanCls = Boolean::class.javaPrimitiveType!!

        val isAllowMethods = clazz.methodsNamed("isAllowBroadcast") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == booleanCls &&
                m.parameterTypes.size == 5 &&
                m.parameterTypes[0] == intCls &&
                m.parameterTypes[1] == String::class.java &&
                m.parameterTypes[2] == intCls &&
                m.parameterTypes[3] == String::class.java &&
                m.parameterTypes[4] == String::class.java
        }
        val deferMethods = clazz.methodsNamed("deferBroadcastForMiui") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == booleanCls &&
                m.parameterTypes.size == 1 &&
                m.parameterTypes[0] == String::class.java
        }
        val triggerMethods = clazz.methodsNamed("triggerGMSLimitAction") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == java.lang.Void.TYPE &&
                m.parameterCount == 0
        }
        val gmsLimitField = clazz.fieldOrNull("mGmsLimitEnabled")
            ?.takeIf { f ->
                f.type == booleanCls && !Modifier.isStatic(f.modifiers) && !Modifier.isFinal(f.modifiers)
            }
        val getPkgFromUid: Method? = clazz.methodOrNull("getPackageNameFromUid", intCls)
            ?.takeIf { it.returnType == String::class.java }

        if (isAllowMethods.isEmpty() && deferMethods.isEmpty() &&
            (triggerMethods.isEmpty() || gmsLimitField == null)
        ) {
            throw IllegalStateException("$tag: GreezeManagerService anchors missing")
        }

        var mountedHere = 0
        for (m in isAllowMethods) {
            safeBefore(m, label = "${tag}_isAllowBroadcast") { param ->
                val callerPkg = param.args.getOrNull(1) as? String
                val calleeUid = param.args.getOrNull(2) as? Int
                var calleePkg = param.args.getOrNull(3) as? String
                val action = param.args.getOrNull(4) as? String
                if (calleeUid != null && getPkgFromUid != null && param.thisObject != null) {
                    val resolved = runCatching { getPkgFromUid.invoke(param.thisObject, calleeUid) as? String }.getOrNull()
                    if (!resolved.isNullOrEmpty()) calleePkg = resolved
                }
                if (ServerGmsDozePolicy.shouldAllowGreezeBroadcast(callerPkg, calleePkg, action)) {
                    param.setResultValue(true)
                }
            }
            mountedHere++
        }

        for (m in deferMethods) {
            safeBefore(m, label = "${tag}_deferBroadcastForMiui") { param ->
                val action = param.args.getOrNull(0) as? String
                if (ServerGmsDozePolicy.shouldSkipBroadcastDefer(action)) {
                    param.setResultValue(false)
                }
            }
            mountedHere++
        }

        if (triggerMethods.isNotEmpty() && gmsLimitField != null) {
            for (m in triggerMethods) {
                safeBefore(m, label = "${tag}_triggerGmsBefore") { param ->
                    writeBooleanFieldSafe(gmsLimitField, param.thisObject, false)
                }
                safeAfter(m, label = "${tag}_triggerGmsAfter") { param ->
                    writeBooleanFieldSafe(gmsLimitField, param.thisObject, false)
                }
                mountedHere++
            }
        }
        if (mountedHere == 0) {
            throw IllegalStateException("$tag: no GreezeManagerService hooks mounted")
        }
    }

    private fun hookDomesticPolicy() {
        val clazz = findClassOrNull("com.miui.server.greeze.DomesticPolicyManager", target.classLoader)
            ?: throw ClassNotFoundException("com.miui.server.greeze.DomesticPolicyManager")
        val methods = clazz.methodsNamed("deferBroadcast") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == Boolean::class.javaPrimitiveType &&
                m.parameterTypes.size == 1 &&
                m.parameterTypes[0] == String::class.java
        }
        if (methods.isEmpty()) {
            throw IllegalStateException("$tag: DomesticPolicyManager.deferBroadcast(String)Z missing")
        }
        for (m in methods) {
            safeBefore(m, label = "${tag}_domesticDeferBroadcast") { param ->
                val action = param.args.getOrNull(0) as? String
                if (ServerGmsDozePolicy.shouldSkipBroadcastDefer(action)) {
                    param.setResultValue(false)
                }
            }
        }
    }

    private fun hookProcessPolicyWhitelist() {
        val clazz = findClassOrNull("com.android.server.am.ProcessPolicy", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.am.ProcessPolicy")
        val methods = clazz.methodsNamed("getWhiteList") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                List::class.java.isAssignableFrom(m.returnType) &&
                m.parameterTypes.size == 1 &&
                m.parameterTypes[0] == Int::class.javaPrimitiveType
        }
        if (methods.isEmpty()) {
            throw IllegalStateException("$tag: ProcessPolicy.getWhiteList(int) missing")
        }
        for (m in methods) {
            safeAfter(m, label = "${tag}_getWhiteList") { param ->
                val flags = param.args.getOrNull(0) as? Int ?: return@safeAfter
                if (!ServerGmsDozePolicy.shouldAppendGmsToWhitelist(flags)) return@safeAfter
                val original = (param.result as? List<*>)?.filterIsInstance<String>()
                param.result = ServerGmsDozePolicy.mergeWhitelist(original, flags)
            }
        }
    }

    private fun hookBroadcastAutoStart() {
        val clazz = findClassOrNull("com.android.server.am.BroadcastQueueModernStubImpl", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.am.BroadcastQueueModernStubImpl")
        val recordClass = findClassOrNull("com.android.server.am.BroadcastRecord", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.am.BroadcastRecord")

        val methods = clazz.methodsNamed("checkApplicationAutoStart") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == Boolean::class.javaPrimitiveType &&
                m.parameterTypes.size == 3 &&
                m.parameterTypes[1].name == "com.android.server.am.BroadcastRecord"
        }
        val callerField = recordClass.fieldOrNull("callerPackage")
            ?.takeIf { f -> f.type == String::class.java && !Modifier.isStatic(f.modifiers) }
        val intentField = recordClass.fieldOrNull("intent")
            ?.takeIf { f -> f.type.name == "android.content.Intent" && !Modifier.isStatic(f.modifiers) }

        if (methods.isEmpty() || callerField == null || intentField == null) {
            throw IllegalStateException("$tag: checkApplicationAutoStart or BroadcastRecord fields missing")
        }

        for (m in methods) {
            safeBefore(m, label = "${tag}_checkApplicationAutoStart") { param ->
                val record = param.args.getOrNull(1) ?: return@safeBefore
                val caller = runCatching { callerField.get(record) as? String }.getOrNull()
                val intent = runCatching { intentField.get(record) as? Intent }.getOrNull()
                if (caller != null && ServerGmsDozePolicy.isGmsPackage(caller) &&
                    ServerGmsDozePolicy.isFcmAction(intent?.action)
                ) {
                    param.setResultValue(true)
                }
            }
        }
    }

    private fun hookAmsBroadcastExemption() {
        val amsClass = findClassOrNull("com.android.server.am.ActivityManagerService", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.am.ActivityManagerService")
        val processRecordClass = findClassOrNull("com.android.server.am.ProcessRecord", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.am.ProcessRecord")
        val pemClass = findClassOrNull("android.os.PowerExemptionManager", target.classLoader)
            ?: throw ClassNotFoundException("android.os.PowerExemptionManager")

        val methods = amsClass.methodsNamed("broadcastIntentWithFeature") { m ->
            !Modifier.isAbstract(m.modifiers) && m.returnType == Int::class.javaPrimitiveType
        }
        if (methods.isEmpty()) {
            throw IllegalStateException("$tag: broadcastIntentWithFeature returning int not found")
        }

        val getRecordMethod: Method = amsClass.methodsNamed("getRecordForAppLOSP") { m ->
            m.parameterTypes.size == 1 && m.parameterTypes[0].name == "android.app.IApplicationThread"
        }.firstOrNull() ?: throw NoSuchMethodException("ActivityManagerService.getRecordForAppLOSP(IApplicationThread)")
        val infoField: Field = processRecordClass.fieldOrNull("info")
            ?.takeIf { f -> f.type == ApplicationInfo::class.java && !Modifier.isStatic(f.modifiers) }
            ?: throw NoSuchFieldException("ProcessRecord.info")
        val contextField: Field = amsClass.fieldOrNull("mContext")
            ?.takeIf { f -> Context::class.java.isAssignableFrom(f.type) && !Modifier.isStatic(f.modifiers) }
            ?: throw NoSuchFieldException("ActivityManagerService.mContext")

        val pemCtor: Constructor<*> = pemClass.getDeclaredConstructor(Context::class.java)
        val pemAddMethod: Method = pemClass.methodOrNull(
            "addToTemporaryAllowList",
            String::class.java,
            Int::class.javaPrimitiveType!!,
            String::class.java,
            Long::class.javaPrimitiveType!!,
        )?.takeIf { it.returnType == java.lang.Void.TYPE }
            ?: throw NoSuchMethodException("PowerExemptionManager.addToTemporaryAllowList")

        var mountedCount = 0
        for (m in methods) {
            val intentIdx = ServerGmsDozePolicy.intentIndexOfTypeNames(m.parameterTypes.map { it.name })
            if (intentIdx < 0 || m.parameterTypes.getOrNull(0)?.name != "android.app.IApplicationThread") continue

            HookHelper.deoptimize(m)
            HookHelper.intercept(m) { chain ->
                val fcmIntent = chain.args.getOrNull(intentIdx) as? Intent
                val callerPkg = resolveCallerPackage(chain, getRecordMethod, infoField)

                if (fcmIntent == null ||
                    !ServerGmsDozePolicy.shouldExemptTemporaryPush(callerPkg, fcmIntent.action)
                ) {
                    chain.proceed()
                } else {
                    // 先申请官方临时豁免（任何 binder/反射异常都吞掉，不影响广播发送）
                    try {
                        val ctx = contextField.get(chain.thisObject) as? Context
                        if (ctx != null) {
                            val pem = powerExemptionManagerInstance ?: pemCtor.newInstance(ctx).also {
                                powerExemptionManagerInstance = it
                            }
                            val targetPkg = fcmIntent.`package` ?: GmsDozeFixKeys.TARGET_GMS
                            pemAddMethod.invoke(
                                pem,
                                targetPkg,
                                REASON_PUSH_MESSAGING_OVER_QUOTA,
                                EXEMPTION_REASON_TAG,
                                EXEMPTION_DURATION_MS,
                            )
                        }
                    } catch (_: Throwable) {
                    }

                    val origFlags = fcmIntent.flags
                    val hasFlagAlready = (origFlags and Intent.FLAG_INCLUDE_STOPPED_PACKAGES) != 0
                    if (!hasFlagAlready) {
                        try {
                            fcmIntent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES)
                        } catch (_: Throwable) {
                        }
                    }
                    try {
                        chain.proceed()
                    } finally {
                        if (!hasFlagAlready) {
                            try {
                                fcmIntent.flags = origFlags
                            } catch (_: Throwable) {
                            }
                        }
                    }
                }
            }
            mountedCount++
        }
        if (mountedCount == 0) {
            throw IllegalStateException("$tag: no broadcastIntentWithFeature overload matched expected signature")
        }
    }

    private fun writeBooleanFieldSafe(field: Field, self: Any?, value: Boolean) {
        if (self == null) return
        try {
            field.setBoolean(self, value)
        } catch (_: Throwable) {
        }
    }

    private fun resolveCallerPackage(
        chain: XposedInterface.Chain,
        getRecordMethod: Method,
        infoField: Field,
    ): String? = runCatching {
        val caller = chain.args.getOrNull(0) ?: return@runCatching null
        val record = getRecordMethod.invoke(chain.thisObject, caller) ?: return@runCatching null
        val appInfo = infoField.get(record) as? ApplicationInfo
        appInfo?.packageName
    }.getOrNull()

    private companion object {
        const val REASON_PUSH_MESSAGING_OVER_QUOTA: Int = 102
        const val EXEMPTION_REASON_TAG: String = "GOOGLE_C2DM"
        const val EXEMPTION_DURATION_MS: Long = 2000L
    }
}

/** 相关功能 GMS Doze system 侧 Load。 */
class GmsDozeServerLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("system")

    override fun onPackageLoaded(target: PackageTarget) {
        if (!target.isSystemServer) return
        if (GmsDozeFixKeys.isServerEnabled()) {
            initHook(GmsDozeServerHook(), true)
        }
    }
}

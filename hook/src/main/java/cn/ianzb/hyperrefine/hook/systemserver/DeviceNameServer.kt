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

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.settings.DeviceNameBypassKeys
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import cn.ianzb.hyperrefine.hook.xposed.methodsNamed
import cn.ianzb.hyperrefine.hook.xposed.safeAfter
import cn.ianzb.hyperrefine.hook.xposed.safeBefore
import io.github.libxposed.api.XposedInterface.HookHandle
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/** 设备名绕过纯判定（无 Android 方法调用，供 JVM 单测）。 */
internal object ServerDeviceNamePolicy {
    /** 返回参数列表中首个 String 参数下标，找不到返回 -1。 */
    fun stringArgIndex(parameterTypes: List<Class<*>>): Int =
        parameterTypes.indexOf(String::class.java)

    /** String 返回值方法的结果选择：优先原输入名称，缺失时回退当前结果，绝不返回 Boolean。 */
    fun selectOriginalName(inputName: String?, currentResult: String?): String? =
        inputName ?: currentResult

    /** 是否已加载到 Wi-Fi 模块包下的入口类（拿到其 ClassLoader 后即可解析 WifiOptimizationStub）。 */
    fun isWifiServiceClassName(className: String?): Boolean =
        className?.startsWith("com.android.server.wifi.") == true
}

/**
 * 相关功能 system_server 侧设备名敏感词校验绕过（DeviceNameBypassKeys.SERVER_SIDE）。
 *
 * 已核对当前 `wifi-apex`（service-wifi.jar）字节码事实：
 * - 旧 `com.android.server.wifi.Utils.checkDeviceNameIsIllegalSync` 不存在（不照搬参考写 boolean false）；
 * - 静态门面 `com.android.server.wifi.WifiOptimizationStub`（非抽象 static 方法，可直接 hook 避免接口 abstract 不生效）：
 *   1. `checkP2pDeviceNameIsIllegalSync(Context, int, String)String`：调用方（`WifiP2pServiceImpl$P2pStateMachine`）
 *      直接把返回 String 赋给 `deviceName`，门面内部 `sIntance == null` 兜底也是 `return` 第 3 个参数（原名称 String）。
 *      故 before 直接 `setResultValue(原 String 名称)` 跳过校验并返回原名。
 *   2. `judgeAndSetDeviceName(String, int)String`：返回 String 作为最终持久化设备名；after 保持输入原名称 String。
 *   3. `checkApSsidIsIllegalSync(SoftApConfiguration, Context, int)SoftApConfiguration`：`SoftApManager.startSoftAp()`
 *      直接把返回配置赋给 `mCurrentSoftApConfiguration`；before 直接返回入参原 `SoftApConfiguration`（保留用户 SSID，
 *      跳过不合规改名逻辑），返回类型与签名完全一致。
 *
 * 类加载：`WifiOptimizationStub` 在 Wi-Fi APEX 独立 ClassLoader 中。先用 `target.classLoader` 尝试即时解析；
 * 未加载则按参考 hook `SystemServiceManager.loadClassFromLoader(String, ClassLoader)Class` after，
 * 从返回的 `Class.classLoader` 拿真实 Wi-Fi 类加载器挂载，成功后 `unhook()` 卸载该 loader hook 并用 AtomicBoolean 去重。
 */
class DeviceNameServerHook : BaseHook() {
    override val key: String = DeviceNameBypassKeys.SERVER_SIDE

    private val installed = AtomicBoolean(false)
    private val mountLock = Any()
    private val loaderLock = Any()
    private val loaderHandles = mutableListOf<HookHandle>()

    override fun init() {
        if (tryInstallOnLoader(target.classLoader, failOnMismatch = true)) return

        val ssmClass = findClassOrNull("com.android.server.SystemServiceManager", target.classLoader)
            ?: throw ClassNotFoundException("com.android.server.SystemServiceManager")
        val loaderMethods = ssmClass.methodsNamed("loadClassFromLoader") { m ->
            !Modifier.isAbstract(m.modifiers) &&
                m.returnType == Class::class.java &&
                m.parameterTypes.size == 2 &&
                m.parameterTypes[0] == String::class.java &&
                m.parameterTypes[1] == ClassLoader::class.java
        }
        if (loaderMethods.isEmpty()) {
            throw NoSuchMethodException("$tag: SystemServiceManager.loadClassFromLoader(String, ClassLoader)Class")
        }

        for (m in loaderMethods) {
            val handle = safeAfter(m, label = "${tag}_loadClassFromLoader") { param ->
                if (installed.get()) return@safeAfter
                val argName = param.args.getOrNull(0) as? String
                val loadedClass = param.result as? Class<*>
                val className = loadedClass?.name ?: argName
                if (!ServerDeviceNamePolicy.isWifiServiceClassName(className)) return@safeAfter
                val wifiLoader = loadedClass?.classLoader ?: (param.args.getOrNull(1) as? ClassLoader)
                tryInstallOnLoader(wifiLoader, failOnMismatch = false)
            }
            synchronized(loaderLock) {
                if (installed.get()) {
                    try {
                        handle.unhook()
                    } catch (_: Throwable) {
                    }
                } else {
                    loaderHandles.add(handle)
                }
            }
        }
        HookHelper.log("$tag: waiting for Wi-Fi module ClassLoader via loadClassFromLoader")
    }

    private fun tryInstallOnLoader(loader: ClassLoader?, failOnMismatch: Boolean): Boolean {
        if (loader == null) return false
        if (installed.get()) {
            unhookLoaderHandle()
            return true
        }
        val stubClass = findClassOrNull(WIFI_OPT_STUB_CLASS, loader) ?: return false

        synchronized(mountLock) {
            if (installed.get()) return true
            try {
                val p2pMethods = stubClass.methodsNamed("checkP2pDeviceNameIsIllegalSync") { m ->
                    Modifier.isStatic(m.modifiers) &&
                        !Modifier.isAbstract(m.modifiers) &&
                        m.returnType == String::class.java &&
                        m.parameterTypes.size == 3 &&
                        m.parameterTypes[0].name == "android.content.Context" &&
                        m.parameterTypes[1] == Int::class.javaPrimitiveType &&
                        m.parameterTypes[2] == String::class.java
                }
                val judgeMethods = stubClass.methodsNamed("judgeAndSetDeviceName") { m ->
                    Modifier.isStatic(m.modifiers) &&
                        !Modifier.isAbstract(m.modifiers) &&
                        m.returnType == String::class.java &&
                        m.parameterTypes.size == 2 &&
                        m.parameterTypes[0] == String::class.java &&
                        m.parameterTypes[1] == Int::class.javaPrimitiveType
                }
                val apMethods = stubClass.methodsNamed("checkApSsidIsIllegalSync") { m ->
                    Modifier.isStatic(m.modifiers) &&
                        !Modifier.isAbstract(m.modifiers) &&
                        m.returnType.name == "android.net.wifi.SoftApConfiguration" &&
                        m.parameterTypes.size == 3 &&
                        m.parameterTypes[0].name == "android.net.wifi.SoftApConfiguration" &&
                        m.parameterTypes[1].name == "android.content.Context" &&
                        m.parameterTypes[2] == Int::class.javaPrimitiveType
                }

                if (p2pMethods.isEmpty() || judgeMethods.isEmpty() || apMethods.isEmpty()) {
                    throw NoSuchMethodException(
                        "$tag: WifiOptimizationStub name-check signatures mismatch " +
                            "(p2p=${p2pMethods.size}, judge=${judgeMethods.size}, ap=${apMethods.size})",
                    )
                }

                val mountedHandles = mutableListOf<HookHandle>()
                try {
                    for (m in p2pMethods) {
                        mountedHandles += safeBefore(m, label = "${tag}_p2pName") { param ->
                            val input = stringParam(param.args, 2)
                            val resolved = ServerDeviceNamePolicy.selectOriginalName(input, null)
                            if (resolved != null) param.setResultValue(resolved)
                        }
                    }
                    for (m in judgeMethods) {
                        mountedHandles += safeAfter(m, label = "${tag}_judgeName") { param ->
                            val input = stringParam(param.args, 0)
                            val resolved = ServerDeviceNamePolicy.selectOriginalName(input, param.result as? String)
                            if (resolved != null) param.result = resolved
                        }
                    }
                    for (m in apMethods) {
                        val cfgType = m.returnType
                        mountedHandles += safeBefore(m, label = "${tag}_apSsid") { param ->
                            val originalCfg = param.args.getOrNull(0)
                            if (originalCfg != null && cfgType.isInstance(originalCfg)) {
                                param.setResultValue(originalCfg)
                            }
                        }
                    }
                } catch (t: Throwable) {
                    mountedHandles.forEach { h ->
                        try {
                            h.unhook()
                        } catch (_: Throwable) {
                        }
                    }
                    throw t
                }

                installed.set(true)
                unhookLoaderHandle()
                HookHelper.log("$tag: hooked WifiOptimizationStub on ${loader.javaClass.name}")
                return true
            } catch (t: Throwable) {
                if (failOnMismatch) throw t
                HookHelper.log("$tag: Wi-Fi device name hook failed on loader ${loader.javaClass.name}", t)
                unhookLoaderHandle()
                return false
            }
        }
    }

    private fun unhookLoaderHandle() {
        val snapshot: List<HookHandle>
        synchronized(loaderLock) {
            if (loaderHandles.isEmpty()) return
            snapshot = loaderHandles.toList()
            loaderHandles.clear()
        }
        for (h in snapshot) {
            try {
                h.unhook()
            } catch (_: Throwable) {
            }
        }
    }

    private fun stringParam(args: List<Any?>, index: Int): String? = args.getOrNull(index) as? String

    private companion object {
        const val WIFI_OPT_STUB_CLASS = "com.android.server.wifi.WifiOptimizationStub"
    }
}

/** 相关功能 system 侧设备名校验绕过 Load。 */
class DeviceNameServerExtraLoad : BaseLoad() {
    override val targetPackages: List<String> = listOf("system")

    override fun onPackageLoaded(target: PackageTarget) {
        if (!target.isSystemServer) return
        if (DeviceNameBypassKeys.isServerEnabled()) {
            initHook(DeviceNameServerHook(), true)
        }
    }
}

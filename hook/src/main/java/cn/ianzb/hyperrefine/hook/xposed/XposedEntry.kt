package cn.ianzb.hyperrefine.hook.xposed

import android.annotation.SuppressLint
import android.app.Application
import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.HookEntryRegistry
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.safemode.SafeModeManager
import cn.ianzb.hyperrefine.hook.status.HookStatusReporter
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam

/**
 * libxposed API 102 模块入口。
 *
 * 负责：初始化封装层、按包分发 Load。
 */
class XposedEntry : XposedModule() {

    override fun onModuleLoaded(param: ModuleLoadedParam) {
        HookHelper.init(this)
        runCatching { HookPrefs.init(getRemotePreferences(HookPrefs.GROUP)) }
            .onFailure { HookHelper.log("module loaded: HookPrefs init failed", it) }
        runCatching { SafeModeManager.init(this) }
            .onFailure { HookHelper.log("module loaded: SafeMode init failed", it) }
        HookHelper.log("module loaded in ${param.processName}")
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (!param.isFirstPackage) return
        // 保证开机 / 冷启动时即使 onModuleLoaded 顺序异常也能读到最新配置。
        runCatching { HookPrefs.init(getRemotePreferences(HookPrefs.GROUP)) }
            .onFailure { HookHelper.log("package ready: HookPrefs init failed", it) }
        runCatching { SafeModeManager.init(this) }
            .onFailure { HookHelper.log("package ready: SafeMode init failed", it) }
        // 兜底：重复崩溃时自动跳过该包全部 hook，避免系统应用反复崩溃导致无法开机。
        val safeMode = runCatching { SafeModeManager.handleStart(param.packageName) }
            .onFailure { HookHelper.log("package ready: SafeMode check failed", it) }
            .getOrDefault(false)
        if (safeMode) return

        val target = runCatching { PackageTarget.from(param) }
            .onFailure { HookHelper.log("package ready: target build failed: ${param.packageName}", it) }
            .getOrNull()
        val processName = target?.processName
            ?: runCatching { param.applicationInfo.processName }.getOrNull()
            ?: param.packageName
        // Hook 初始化前先上报启动信号：即使后续初始化导致崩溃，App 侧也能计数并触发安全模式。
        runCatching { HookStatusReporter.markProcessStart(param.packageName, processName) }
            .onFailure { HookHelper.log("package ready: startup report failed", it) }
        if (target == null) return

        val loads = HookEntryRegistry.loadsFor(target.packageName)
        if (loads.any { it.requiresAttachedApplication }) {
            installAfterApplicationAttach(target, loads)
        } else {
            installLoadsAndFlush(target, loads)
        }
    }

    @SuppressLint("DiscouragedPrivateApi")
    private fun installAfterApplicationAttach(target: PackageTarget, loads: List<BaseLoad>) {
        var installed = false
        runCatching {
            HookHelper.findAndHookMethodAfter(Application::class.java, "attach", Context::class.java) { param ->
                val context = param.args.getOrNull(0) as? Context ?: return@findAndHookMethodAfter
                if (!installed && context.packageName == target.packageName) {
                    installed = true
                    installLoadsAndFlush(target.withAppContext(context), loads)
                }
            }
        }.onFailure { HookHelper.log("Application.attach unavailable for ${target.packageName}", it) }
    }

    private fun installLoadsAndFlush(target: PackageTarget, loads: List<BaseLoad>) {
        loads.forEach { load ->
            runCatching { load.onPackageReady(target) }
                .onFailure { HookHelper.log("load failed: ${load.javaClass.simpleName} @ ${target.packageName}", it) }
        }
        // 全部 Load 完成后统一上报生效状态（每个进程一次广播；多 Load 不会互相顶掉）。
        runCatching { HookStatusReporter.flush(target.packageName, target.processName) }
            .onFailure { HookHelper.log("package ready: status flush failed", it) }
    }

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        runCatching { HookPrefs.init(getRemotePreferences(HookPrefs.GROUP)) }
            .onFailure { HookHelper.log("system server: HookPrefs init failed", it) }
        // 接入兜底机制，防止 system_server 崩溃导致无法开机。
        runCatching { SafeModeManager.init(this) }
            .onFailure { HookHelper.log("system server: SafeMode init failed", it) }
        val safeMode = runCatching { SafeModeManager.handleStart("system") }
            .onFailure { HookHelper.log("system server: SafeMode check failed", it) }
            .getOrDefault(false)
        if (safeMode) {
            HookHelper.log("SafeMode: system_server is in safe mode, skip hooks")
            return
        }
        runCatching { HookStatusReporter.markProcessStart("android", "system_server") }
            .onFailure { HookHelper.log("system server: startup report failed", it) }
        val target = runCatching { PackageTarget.fromSystemServer(param) }
            .onFailure { HookHelper.log("system server: target build failed", it) }
            .getOrNull() ?: return
        HookEntryRegistry.systemServerLoads().forEach { load ->
            runCatching { load.onPackageReady(target) }
                .onFailure { HookHelper.log("system-server load failed: ${load.javaClass.simpleName}", it) }
        }
        // 全部 Load 完成后统一上报生效状态（每个进程一次广播；多 Load 不会互相顶掉）。
        runCatching { HookStatusReporter.flush(target.packageName, target.processName) }
            .onFailure { HookHelper.log("system server: status flush failed", it) }
    }
}

package cn.ianzb.hyperrefine.hook.xposed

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
        HookPrefs.init(getRemotePreferences(HookPrefs.GROUP))
        SafeModeManager.init(this)
        HookHelper.log("module loaded in ${param.processName}")
    }

    override fun onPackageReady(param: PackageReadyParam) {
        if (!param.isFirstPackage) return
        // 保证开机 / 冷启动时即使 onModuleLoaded 顺序异常也能读到最新配置。
        HookPrefs.init(getRemotePreferences(HookPrefs.GROUP))
        SafeModeManager.init(this)
        // 兜底：重复崩溃时自动跳过该包全部 hook，避免系统应用反复崩溃导致无法开机。
        if (SafeModeManager.handleStart(param.packageName)) return
        val target = PackageTarget.from(param)
        HookEntryRegistry.loadsFor(target.packageName).forEach { load ->
            runCatching { load.onPackageReady(target) }
                .onFailure { HookHelper.log("load failed for ${target.packageName}", it) }
        }
        // 全部 Load 完成后统一上报生效状态（每个进程一次广播；多 Load 不会互相顶掉）。
        HookStatusReporter.flush(target.packageName, target.processName)
    }

    override fun onSystemServerStarting(param: SystemServerStartingParam) {
        HookPrefs.init(getRemotePreferences(HookPrefs.GROUP))
        // 接入兜底机制，防止 system_server 崩溃导致无法开机。
        SafeModeManager.init(this)
        if (SafeModeManager.handleStart("system")) {
            HookHelper.log("SafeMode: system_server is in safe mode, skip hooks")
            return
        }
        val target = PackageTarget.fromSystemServer(param)
        HookEntryRegistry.systemServerLoads().forEach { load ->
            runCatching { load.onPackageReady(target) }
                .onFailure { HookHelper.log("system-server load failed: ${load.javaClass.simpleName}", it) }
        }
        // 全部 Load 完成后统一上报生效状态（每个进程一次广播；多 Load 不会互相顶掉）。
        HookStatusReporter.flush(target.packageName, target.processName)
    }
}

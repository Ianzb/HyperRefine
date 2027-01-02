package cn.ianzb.hyperrefine.hook.base

import cn.ianzb.hyperrefine.hook.dexkit.DexKitCacheManager
import cn.ianzb.hyperrefine.hook.nativehook.BaseNativeHook
import cn.ianzb.hyperrefine.hook.rule.HookSkippedException
import cn.ianzb.hyperrefine.hook.rule.VersionContext
import cn.ianzb.hyperrefine.hook.status.HookStatusReporter
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

/**
 * 按目标包组织的一组 hook。
 *
 * 子类在 [onPackageLoaded] 中通过 [initHook] 声明本包需要安装的 Java hook，
 * 通过 [initNativeHook] 声明需要载入的原生 hook 库及其开关。
 */
abstract class BaseLoad {

    /** 本 Load 负责的目标包名。 */
    abstract val targetPackages: List<String>

    /** 等待 Application.attach 完成，供需要使用 Application 上下文与正确类加载器的应用启用。 */
    open val requiresAttachedApplication: Boolean get() = false

    private val pendingHooks = mutableListOf<Pair<BaseHook, Boolean>>()

    private val pendingNativeHooks = mutableListOf<Pair<BaseNativeHook, Boolean>>()

    @Volatile
    private var currentTarget: PackageTarget? = null

    /** 目标包就绪时回调，子类在此注册 hook。 */
    protected open fun onPackageLoaded(target: PackageTarget) {}

    /** 注册一条 hook 及其启用状态（通常来自配置键）。 */
    protected fun initHook(hook: BaseHook, enabled: Boolean) {
        pendingHooks.add(hook to enabled)
    }

    /** 注册一个原生 hook 库及其启用状态（通常来自配置键）。 */
    protected fun initNativeHook(hook: BaseNativeHook, enabled: Boolean) {
        pendingNativeHooks.add(hook to enabled)
    }

    fun onPackageReady(target: PackageTarget) {
        currentTarget = target
        pendingHooks.clear()
        pendingNativeHooks.clear()
        runCatching { onPackageLoaded(target) }
            .onFailure { HookHelper.log("onPackageLoaded failed: ${target.packageName}", it) }

        val needsDexKit = pendingHooks.any { (hook, enabled) ->
            enabled && runCatching { hook.useDexKit() }
                .onFailure { HookHelper.log("${hookLabel(hook)}: useDexKit failed", it) }
                .getOrDefault(false)
        }
        if (needsDexKit && !target.isSystemServer && target.applicationInfo != null) {
            runCatching { DexKitCacheManager.init(target, target.packageName) }
                .onFailure { HookHelper.log("DexKit init failed: ${target.packageName}", it) }
        }

        try {
            pendingHooks.forEach { (hook, enabled) ->
                if (!enabled) return@forEach
                runCatching { install(hook) }
                    .onFailure { HookHelper.log("${hookLabel(hook)}: install aborted @ ${target.packageName}", it) }
            }

            pendingNativeHooks.forEach { (hook, enabled) ->
                if (!enabled) return@forEach
                runCatching { installNative(hook) }
                    .onFailure { HookHelper.log("native hook install aborted @ ${target.packageName}", it) }
            }
        } finally {
            // 生效状态由 XposedEntry 在本包全部 Load 完成后统一上报：
            // 每个进程只发一次广播（作为一次进程启动证据），多 Load 时不会互相顶掉。
            if (needsDexKit) {
                runCatching { DexKitCacheManager.releaseBridge() }
                    .onFailure { HookHelper.log("DexKit release failed: ${target.packageName}", it) }
            }
        }
    }

    private fun hookLabel(hook: BaseHook): String =
        runCatching { hook.tag }.getOrDefault(hook.javaClass.simpleName)

    private fun install(hook: BaseHook) {
        val target = currentTarget ?: return
        val label = hookLabel(hook)
        // 安装前声明的键用于标记「本进程已尝试」；安装后再次读取实际生效键，
        // 以覆盖安装期间才确定动态键的 hook（如按开关决定覆盖范围或多开关共用挂载）。
        val plannedKeys = runCatching { hook.keys.distinct() }
            .onFailure { HookHelper.log("$label: keys resolution failed @ ${target.packageName}", it) }
            .getOrElse { listOfNotNull(runCatching { hook.key }.getOrNull()) }
        plannedKeys.forEach { HookStatusReporter.markEvaluated(it) }
        try {
            if (runCatching { hook.useDexKit() }.getOrDefault(false)) {
                hook.dexKitInitInProgress = true
                val ok = try {
                    hook.initDexKit()
                } finally {
                    hook.dexKitInitInProgress = false
                }
                if (!ok) {
                    HookHelper.log("$label skipped: initDexKit returned false")
                    plannedKeys.forEach { HookStatusReporter.markFailed(it) }
                    return
                }
            }
            val variant = hook.apply(target)
            val activeKeys = runCatching { hook.keys.distinct() }.getOrDefault(plannedKeys)
            val activeSet = activeKeys.toSet()
            plannedKeys.forEach { key ->
                if (key !in activeSet) HookStatusReporter.markFailed(key)
            }
            activeKeys.forEach { HookStatusReporter.markInstalled(it) }
            HookHelper.log("$label hook success${variant?.let { " [$it]" } ?: ""} @ ${target.packageName}")
        } catch (t: HookSkippedException) {
            // 版本 / 设备筛选未命中属于主动跳过。
            HookHelper.log("$label skipped @ ${target.packageName}: ${t.message}")
            plannedKeys.forEach { HookStatusReporter.markFailed(it) }
        } catch (t: Throwable) {
            HookHelper.log("$label hook failed @ ${target.packageName}", t)
            plannedKeys.forEach { HookStatusReporter.markFailed(it) }
        }
    }

    private fun installNative(hook: BaseNativeHook) {
        val target = currentTarget ?: return
        val key = runCatching { hook.key }.getOrNull()
        if (key == null) {
            HookHelper.log("native hook skipped: key resolution failed @ ${target.packageName}")
            return
        }
        try {
            HookStatusReporter.markEvaluated(key)
            if (hook.versionGate != null || !hook.deviceScope.isNullOrEmpty()) {
                val context = VersionContext.of(target.packageName, target.appVersionName, target.appVersionCode)
                if (!hook.appliesTo(context)) {
                    HookHelper.log("$key skipped @ ${target.packageName}: gate not matched | $context")
                    HookStatusReporter.markFailed(key)
                    return
                }
            }
            val ok = try {
                hook.install()
            } catch (t: Throwable) {
                HookHelper.log("native hook load failed: ${hook.libraryName} @ ${target.packageName}", t)
                false
            }
            if (ok) {
                HookHelper.log("native hook loaded: ${hook.libraryName} @ ${target.packageName}")
                HookStatusReporter.markInstalled(key)
            } else {
                if (hook.required) {
                    HookHelper.log("native hook required but not loaded: ${hook.libraryName}")
                }
                HookStatusReporter.markFailed(key)
            }
        } catch (t: Throwable) {
            HookHelper.log("native hook init failed: $key @ ${target.packageName}", t)
            HookStatusReporter.markFailed(key)
        }
    }
}

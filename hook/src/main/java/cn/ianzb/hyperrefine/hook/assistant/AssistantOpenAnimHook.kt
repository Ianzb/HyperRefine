package cn.ianzb.hyperrefine.hook.assistant

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.view.MotionEvent
import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.rule.HookSkippedException
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * 负一屏「打开应用动画」（及关闭缩回动画的启动数据来源）。
 *
 * 1. 记源：真实点击视图（`View.performClick`）、MAML 视图触摸、全局搜索栏触摸；
 * 2. 启动注入：在 `Instrumentation.execStartActivity` 各重载、`ContextImpl.startActivity`
 *    与 `startActivityAsUser`、`PendingIntent.sendAndReturnResult` 拦截由点击源触发的
 *    外部应用启动，合并系统圆角缩放动画 options（`ActivityOptions` 102）；
 * 3. 目标为负一屏自身的内部启动不消费点击源，留给 RouterActivity 等中转后继续打开外部应用。
 *
 * 目标进程：`com.miui.personalassistant`。
 */
class AssistantOpenAnimHook : BaseHook() {

    override val key: String = AssistantKeys.OPEN_ANIM

    override val keys: List<String> = listOf(AssistantKeys.OPEN_ANIM)

    private val installedTouch = ConcurrentHashMap.newKeySet<String>()
    private val logCount = AtomicInteger(0)

    override fun init() {
        val loader = target.classLoader ?: return
        AssistantOpenAnim.attach(loader)
        val launchHooks = installLaunchHooks(loader)
        if (launchHooks == 0) {
            throw HookSkippedException("Activity launch hooks unavailable")
        }
        val arms = installArmHooks(loader)
        if (!arms) scheduleOptionalRetry(loader, 1)
        HookHelper.log("$tag: installed launch=$launchHooks touch=${installedTouch.size} click=$arms")
    }

    // ---------------- 启动注入 ----------------

    private fun installLaunchHooks(loader: ClassLoader): Int {
        var count = 0
        count += hookContextImpl(loader)
        count += hookInstrumentation(loader)
        count += hookPendingIntent(loader)
        return count
    }

    private fun hookContextImpl(loader: ClassLoader): Int {
        val clazz = Reflect.findClassIfExists("android.app.ContextImpl", loader) ?: run {
            HookHelper.log("$tag: android.app.ContextImpl not found")
            return 0
        }
        var count = 0
        for (method in clazz.declaredMethods) {
            val types = method.parameterTypes
            when {
                method.name == "startActivity" &&
                    types.size == 2 &&
                    types[0] == Intent::class.java &&
                    types[1] == Bundle::class.java -> {
                    count += hookLaunchMethod(method, intentIndex = 0, optionsIndex = 1, selfContext = true)
                }

                method.name == "startActivityAsUser" &&
                    types.size == 3 &&
                    types[0] == Intent::class.java &&
                    types[1] == Bundle::class.java &&
                    types[2] == UserHandle::class.java -> {
                    count += hookLaunchMethod(method, intentIndex = 0, optionsIndex = 1, selfContext = true)
                }
            }
        }
        if (count > 0) HookHelper.log("$tag: ContextImpl launch hooks installed ($count)")
        return count
    }

    private fun hookInstrumentation(loader: ClassLoader): Int {
        val clazz = Reflect.findClassIfExists("android.app.Instrumentation", loader) ?: run {
            HookHelper.log("$tag: android.app.Instrumentation not found")
            return 0
        }
        var count = 0
        for (method in clazz.declaredMethods) {
            if (method.name != "execStartActivity") continue
            val types = method.parameterTypes
            val intentIndex = types.indexOfFirst { it == Intent::class.java }
            val optionsIndex = types.indexOfFirst { it == Bundle::class.java }
            if (intentIndex < 0 || optionsIndex < 0) continue
            count += hookLaunchMethod(method, intentIndex, optionsIndex, selfContext = false)
        }
        if (count > 0) HookHelper.log("$tag: Instrumentation launch hooks installed ($count)")
        return count
    }

    private fun hookLaunchMethod(
        method: Method,
        intentIndex: Int,
        optionsIndex: Int,
        selfContext: Boolean,
    ): Int {
        return runCatching {
            HookHelper.deoptimize(method)
            HookHelper.intercept(method) { chain ->
                val args = try {
                    buildLaunchArgs(chain, intentIndex, optionsIndex, selfContext)
                } catch (t: Throwable) {
                    logOnce("launch hook error", t)
                    null
                }
                if (args == null) return@intercept chain.proceed()
                proceedWithFallback(chain, args, "launch options")
            }
            1
        }.onFailure {
            HookHelper.log("$tag: hook ${method.declaringClass.name}.${method.name} failed", it)
        }.getOrDefault(0)
    }

    /** 注入选项被系统拒绝或解析异常时回退原始启动参数，任何异常都不阻断宿主原启动。 */
    private fun proceedWithFallback(
        chain: XposedInterface.Chain,
        args: Array<Any?>,
        label: String,
    ): Any? {
        return try {
            chain.proceed(args)
        } catch (t: Throwable) {
            if (t is VirtualMachineError || t is ThreadDeath) throw t
            logOnce("$label rejected (${t.javaClass.simpleName}), fallback", t)
            chain.proceed()
        }
    }

    private fun buildLaunchArgs(
        chain: XposedInterface.Chain,
        intentIndex: Int,
        optionsIndex: Int,
        selfContext: Boolean,
    ): Array<Any?>? {
        if (!HookPrefs.getBoolean(AssistantKeys.OPEN_ANIM, false)) return null
        val source = AssistantOpenAnim.peekArmed() ?: return null
        val intent = chain.args.getOrNull(intentIndex) as? Intent ?: return null
        val original = chain.args.getOrNull(optionsIndex) as? Bundle
        val context = if (selfContext) {
            chain.thisObject as? Context
        } else {
            chain.args.firstOrNull { it is Context } as? Context
        }
        val prepared = prepareLaunch(source, intent, original, context) ?: return null
        val args = chain.args.toTypedArray()
        args[optionsIndex] = prepared
        return args
    }

    private fun hookPendingIntent(loader: ClassLoader): Int {
        val clazz = Reflect.findClassIfExists("android.app.PendingIntent", loader) ?: run {
            HookHelper.log("$tag: android.app.PendingIntent not found")
            return 0
        }
        val method = clazz.declaredMethods.firstOrNull { candidate ->
            candidate.name == "sendAndReturnResult" &&
                candidate.parameterTypes.size == 7 &&
                candidate.parameterTypes[0] == Context::class.java &&
                candidate.parameterTypes[6] == Bundle::class.java
        } ?: run {
            HookHelper.log("$tag: PendingIntent.sendAndReturnResult(7) not found")
            return 0
        }
        return runCatching {
            HookHelper.deoptimize(method)
            HookHelper.intercept(method) { chain ->
                val args = try {
                    buildPendingArgs(chain)
                } catch (t: Throwable) {
                    logOnce("pending launch hook error", t)
                    null
                }
                if (args == null) return@intercept chain.proceed()
                proceedWithFallback(chain, args, "pending launch options")
            }
            1
        }.onFailure {
            HookHelper.log("$tag: hook PendingIntent.sendAndReturnResult failed", it)
        }.getOrDefault(0)
    }

    private fun buildPendingArgs(chain: XposedInterface.Chain): Array<Any?>? {
        if (!HookPrefs.getBoolean(AssistantKeys.OPEN_ANIM, false)) return null
        val source = AssistantOpenAnim.peekArmed() ?: return null
        val pending = chain.thisObject as? PendingIntent ?: return null
        val isActivity = runCatching {
            Reflect.callMethod(pending, "isActivity") as? Boolean
        }.getOrNull() == true
        if (!isActivity) return null
        val original = chain.args.getOrNull(6) as? Bundle
        val context = chain.args.getOrNull(0) as? Context
        val resolveContext = context ?: source.view.context
        // send 参数 intent 为填充 Intent，PendingIntent 基础 Intent 需反射读取；任一能解析到负一屏自身时按内部启动跳过且不消费。
        val candidates = listOfNotNull(chain.args.getOrNull(2) as? Intent, pendingTargetIntent(pending))
        for (candidate in candidates) {
            val target = explicitTargetPackage(candidate)
                ?: if (candidate.action != null || candidate.data != null) {
                    resolveTargetPackage(candidate, resolveContext)
                } else {
                    null
                }
            if (target != null && AssistantAnimPolicy.shouldSkipTarget(target)) {
                skipLog("skip internal pending target=$target by=${source.by}")
                return null
            }
        }
        val chosen = candidates.firstOrNull { explicitTargetPackage(it) != null } ?: candidates.firstOrNull()
        val prepared = prepareLaunch(
            source,
            intent = chosen,
            originalOptions = original,
            context = context,
            checkTarget = false,
        ) ?: return null
        val args = chain.args.toTypedArray()
        args[6] = prepared
        return args
    }

    private fun explicitTargetPackage(intent: Intent): String? =
        intent.component?.packageName?.takeIf { it.isNotEmpty() }
            ?: intent.getPackage()?.takeIf { it.isNotEmpty() }

    private fun pendingTargetIntent(pending: PendingIntent): Intent? = runCatching {
        Reflect.callMethod(pending, "getIntent") as? Intent
    }.getOrNull()

    /**
     * 构造带系统圆角缩放动画的 Intent / options。
     * 目标为负一屏自身（内部页面）时返回 null 且不消费点击源。
     */
    private fun prepareLaunch(
        source: AssistantOpenAnim.Source,
        intent: Intent?,
        originalOptions: Bundle?,
        context: Context?,
        checkTarget: Boolean = true,
    ): Bundle? {
        if (originalOptions?.containsKey(AssistantOpenAnim.REMOTE_TRANSITION) == true) return null
        val target = intent?.let { resolveTargetPackage(it, context ?: source.view.context) }
        if (checkTarget && target != null && AssistantAnimPolicy.shouldSkipTarget(target)) {
            skipLog("skip internal target=$target by=${source.by}")
            return null
        }
        val animation = AssistantOpenAnim.buildOptions(source, intent) ?: return null
        if (!AssistantOpenAnim.consume(source)) return null
        val merged = Bundle()
        if (originalOptions != null) merged.putAll(originalOptions)
        merged.putAll(animation)
        if (logCount.getAndIncrement() < 24) {
            HookHelper.log("$tag: inject animation target=${target ?: "pending"} by=${source.by} keys=${merged.size()}")
        }
        return merged
    }

    private fun resolveTargetPackage(intent: Intent, context: Context): String? {
        explicitTargetPackage(intent)?.let { return it }
        return runCatching {
            context.packageManager
                .resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY)
                ?.activityInfo
                ?.packageName
        }.getOrNull()
    }

    // ---------------- 记源 ----------------

    private fun installArmHooks(loader: ClassLoader): Boolean {
        var complete = true
        val viewClass = Reflect.findClassIfExists("android.view.View", loader)
        if (viewClass != null && hookPerformClick(viewClass)) {
            // 已安装
        } else {
            complete = false
        }
        for (className in MAML_TOUCH_CLASSES) {
            if (!installTouchHook(loader, className)) complete = false
        }
        if (!installSearchTouchHook(loader)) complete = false
        return complete
    }

    private fun hookPerformClick(viewClass: Class<*>): Boolean {
        val key = "android.view.View.performClick"
        if (installedTouch.contains(key)) return true
        var count = 0
        for (method in viewClass.declaredMethods) {
            if (method.name != "performClick" || method.parameterCount != 0) continue
            runCatching {
                HookHelper.deoptimize(method)
                HookHelper.hookBefore(method) { param ->
                    AssistantOpenAnim.arm(param.thisObject as? View, "click")
                }
                count++
            }.onFailure { HookHelper.log("$tag: hook performClick failed", it) }
        }
        if (count > 0) installedTouch.add(key)
        return count > 0
    }

    private fun installTouchHook(loader: ClassLoader, className: String): Boolean {
        if (installedTouch.contains(className)) return true
        val clazz = Reflect.findClassIfExists(className, loader) ?: return false
        var count = 0
        for (method in clazz.declaredMethods) {
            if (method.name != "onTouchEvent" || method.parameterCount != 1 ||
                method.parameterTypes[0] != MotionEvent::class.java
            ) {
                continue
            }
            runCatching {
                HookHelper.deoptimize(method)
                HookHelper.hookBefore(method) { param ->
                    val view = param.thisObject as? View ?: return@hookBefore
                    AssistantOpenAnim.onTouch(view, param.args.getOrNull(0) as? MotionEvent, "maml")
                }
                count++
            }.onFailure { HookHelper.log("$tag: hook $className.onTouchEvent failed", it) }
        }
        if (count > 0) {
            installedTouch.add(className)
            return true
        }
        return false
    }

    private fun installSearchTouchHook(loader: ClassLoader): Boolean {
        val className = GLOBAL_SEARCH_VIEW
        if (installedTouch.contains(className)) return true
        val clazz = Reflect.findClassIfExists(className, loader) ?: return false
        val method = clazz.declaredMethods.firstOrNull { candidate ->
            candidate.name == "onTouch" &&
                candidate.parameterCount == 2 &&
                candidate.parameterTypes[0] == View::class.java &&
                candidate.parameterTypes[1] == MotionEvent::class.java
        } ?: return false
        return runCatching {
            HookHelper.deoptimize(method)
            HookHelper.hookBefore(method) { param ->
                val target = param.args.getOrNull(0) as? View ?: return@hookBefore
                AssistantOpenAnim.onTouch(target, param.args.getOrNull(1) as? MotionEvent, "search")
            }
            installedTouch.add(className)
            true
        }.onFailure {
            HookHelper.log("$tag: hook GlobalSearchView.onTouch failed", it)
            false
        }.getOrDefault(false)
    }

    private fun scheduleOptionalRetry(loader: ClassLoader, attempt: Int) {
        if (attempt > MAX_OPTIONAL_RETRIES) {
            HookHelper.log("$tag: optional touch classes missing after $MAX_OPTIONAL_RETRIES retries: ${MAML_TOUCH_CLASSES + GLOBAL_SEARCH_VIEW}")
            return
        }
        Handler(Looper.getMainLooper()).postDelayed({
            val complete = installArmHooks(loader)
            if (complete) {
                HookHelper.log("$tag: optional touch hooks installed after retry $attempt")
            } else {
                scheduleOptionalRetry(loader, attempt + 1)
            }
        }, 800L * attempt)
    }

    private fun skipLog(message: String) {
        if (logCount.getAndIncrement() < 24) HookHelper.log("$tag: $message")
    }

    private fun logOnce(message: String, error: Throwable? = null) {
        if (logCount.getAndIncrement() < 24) {
            if (error == null) HookHelper.log("$tag: $message") else HookHelper.log("$tag: $message", error)
        }
    }

    private companion object {
        const val MAX_OPTIONAL_RETRIES = 3
        const val GLOBAL_SEARCH_VIEW = "com.miui.personalassistant.homepage.header.GlobalSearchView"

        val MAML_TOUCH_CLASSES = listOf(
            "com.miui.maml.component.MamlView",
            "com.miui.maml.elements.LayerScreenElement\$LayerView",
            "com.miui.maml.component.MamlSurface",
        )
    }
}

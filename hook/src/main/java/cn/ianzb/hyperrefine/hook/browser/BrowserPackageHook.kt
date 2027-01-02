package cn.ianzb.hyperrefine.hook.browser

import android.app.Application
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect

/**
 * 伪装小米浏览器「已安装」，并把互传 / 复制直达里的小米浏览器图标、名称替换为默认浏览器
 * （独立实现，思路参考 Fxxk-MiBrowser，MIT）。
 *
 * 系统组件在检测到小米浏览器未安装时，会把 http 链接改写成 `market://details?id=com.android.browser`
 * 下载页；这里让 `PackageManager` 认为它存在，从源头避免改写。含自查询放行，避免浏览器进程读自身信息被拦截。
 */
class BrowserPackageHook : BaseHook() {

    override val key: String = BrowserKeys.FAKE_INSTALLED

    override fun init() {
        val loader = target.classLoader ?: return
        val pmClass = Reflect.findClassIfExists("android.app.ApplicationPackageManager", loader)
            ?: Reflect.findClassIfExists("android.app.ApplicationPackageManager")
            ?: return

        hookInfoQuery(pmClass, "getPackageInfo", Integer.TYPE, ::buildFakePackageInfo)
        hookInfoQuery(pmClass, "getPackageInfo", PackageManager.PackageInfoFlags::class.java, ::buildFakePackageInfo)
        hookInfoQuery(pmClass, "getApplicationInfo", Integer.TYPE, ::buildFakeApplicationInfo)
        hookInfoQuery(pmClass, "getApplicationInfo", PackageManager.ApplicationInfoFlags::class.java, ::buildFakeApplicationInfo)

        hookLaunchIntent(pmClass)
        hookIconsAndLabel(pmClass)
        if (target.packageName == BrowserKeys.PKG_AI_ENGINE) hookHyperAiInstallCheck(loader)
    }

    private fun hookHyperAiInstallCheck(loader: ClassLoader) {
        val candidates = listOf(
            "com.xiaomi.aicr.copydirect.util.SmartPasswordUtils",
            "b59",
            "c59",
            "i26",
            "vha",
            "sa9",
        )
        var hookedAny = false
        for (className in candidates) {
            val owner = Reflect.findClassIfExists(className, loader) ?: continue
            if (hookInstallCheckMethods(owner, className) > 0) hookedAny = true
        }
        if (!hookedAny) {
            HookHelper.log("$tag: HyperAI install check not found in candidate classes")
        }
    }

    private fun hookInstallCheckMethods(owner: Class<*>, className: String): Int {
        var hooked = 0
        for (methodName in listOf("isInstallForApp", "A")) {
            val method = runCatching {
                Reflect.findMethodIfExists(owner, methodName, Context::class.java, String::class.java)
            }.getOrNull() ?: continue
            if (hookInstallCheck(owner, className, method)) hooked++
        }
        if (hooked > 0) return hooked

        val discovered = owner.declaredMethods.filter { method ->
            method.returnType == java.lang.Boolean.TYPE &&
                method.parameterTypes.size == 2 &&
                method.parameterTypes[0] == Context::class.java &&
                method.parameterTypes[1] == String::class.java
        }
        for (method in discovered) {
            if (hookInstallCheck(owner, className, method)) hooked++
        }
        return hooked
    }

    private fun hookInstallCheck(owner: Class<*>, className: String, method: java.lang.reflect.Method): Boolean =
        runCatching {
            HookHelper.hookBefore(method) { param ->
                if (XiaomiBrowserPackages.isBrowser(param.args.getOrNull(1) as? String)) {
                    param.setResultValue(true)
                }
            }
            HookHelper.log("$tag: HyperAI install check installed on $className.${method.name}")
            true
        }.getOrElse {
            HookHelper.log("$tag: HyperAI install check hook failed on $className.${method.name}", it)
            false
        }

    private fun hookInfoQuery(
        pmClass: Class<*>,
        name: String,
        flagType: Class<*>,
        builder: (String) -> Any,
    ) {
        val method = Reflect.findMethodIfExists(pmClass, name, String::class.java, flagType) ?: return
        runCatching {
            HookHelper.hookBefore(method) { param ->
                val pkg = param.args.getOrNull(0) as? String ?: return@hookBefore
                if (!XiaomiBrowserPackages.isBrowser(pkg)) return@hookBefore
                if (currentProcessName() == pkg) return@hookBefore
                val flags = when (val requested = param.args.getOrNull(1)) {
                    is Int -> requested.toLong()
                    is PackageManager.PackageInfoFlags -> requested.value
                    is PackageManager.ApplicationInfoFlags -> requested.value
                    else -> return@hookBefore
                }
                // 风险防护等功能读取真实 Manifest 元数据，不能用安装状态占位对象代替。
                if ((flags and PackageManager.GET_META_DATA.toLong()) != 0L) return@hookBefore
                param.setResultValue(builder(pkg))
            }
        }.onFailure { HookHelper.log("$tag: hook $name failed", it) }
    }

    private fun hookLaunchIntent(pmClass: Class<*>) {
        val method = Reflect.findMethodIfExists(pmClass, "getLaunchIntentForPackage", String::class.java) ?: return
        runCatching {
            HookHelper.hookAfter(method) { param ->
                val pkg = param.args.getOrNull(0) as? String ?: return@hookAfter
                if (XiaomiBrowserPackages.isBrowser(pkg) && param.result == null) {
                    param.result = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_LAUNCHER)
                        setPackage(pkg)
                    }
                }
            }
        }.onFailure { HookHelper.log("$tag: hook getLaunchIntentForPackage failed", it) }
    }

    private fun hookIconsAndLabel(pmClass: Class<*>) {
        Reflect.findMethodIfExists(pmClass, "getApplicationIcon", String::class.java)?.let { method ->
            runCatching {
                HookHelper.hookBefore(method) { param ->
                    val pkg = param.args.getOrNull(0) as? String ?: return@hookBefore
                    if (!shouldSwapIcon(pkg)) return@hookBefore
                    currentApplication()?.let { ctx ->
                        runCatching { ctx.packageManager.getApplicationIcon(defaultBrowserPkg(ctx) ?: return@hookBefore) }
                            .onSuccess { param.setResultValue(it) }
                    }
                }
            }
        }
        Reflect.findMethodIfExists(pmClass, "getApplicationIcon", ApplicationInfo::class.java)?.let { method ->
            runCatching {
                HookHelper.hookBefore(method) { param ->
                    val info = param.args.getOrNull(0) as? ApplicationInfo ?: return@hookBefore
                    if (!shouldSwapIcon(info.packageName)) return@hookBefore
                    currentApplication()?.let { ctx ->
                        runCatching { ctx.packageManager.getApplicationIcon(defaultBrowserPkg(ctx) ?: return@hookBefore) }
                            .onSuccess { param.setResultValue(it) }
                    }
                }
            }
        }
        Reflect.findMethodIfExists(pmClass, "getApplicationLabel", ApplicationInfo::class.java)?.let { method ->
            runCatching {
                HookHelper.hookBefore(method) { param ->
                    val info = param.args.getOrNull(0) as? ApplicationInfo ?: return@hookBefore
                    if (!shouldSwapHyperAiLabel(info.packageName)) return@hookBefore
                    val ctx = currentApplication() ?: return@hookBefore
                    val pkg = defaultBrowserPkg(ctx) ?: return@hookBefore
                    runCatching {
                        val ai = ctx.packageManager.getApplicationInfo(
                            pkg, PackageManager.ApplicationInfoFlags.of(0L)
                        )
                        param.setResultValue(ctx.packageManager.getApplicationLabel(ai))
                    }
                }
            }
        }
    }

    private fun shouldSwapIcon(pkg: String?): Boolean {
        if (!XiaomiBrowserPackages.isBrowser(pkg)) return false
        val proc = currentProcessName()
        return proc == BrowserKeys.PKG_MISHARE || proc == BrowserKeys.PKG_AI_ENGINE
    }

    private fun shouldSwapHyperAiLabel(pkg: String?): Boolean {
        if (!XiaomiBrowserPackages.isBrowser(pkg)) return false
        return currentProcessName() == BrowserKeys.PKG_AI_ENGINE
    }

    private fun defaultBrowserPkg(ctx: Context): String? {
        val info = BrowserDefaultResolver.resolve(ctx) ?: return null
        return if (info.isDefault) info.packageName else null
    }

    private fun buildFakePackageInfo(packageName: String): PackageInfo = PackageInfo().apply {
        this.packageName = packageName
        versionName = "1.0"
        @Suppress("DEPRECATION")
        versionCode = 1
        applicationInfo = buildFakeApplicationInfo(packageName)
    }

    private fun buildFakeApplicationInfo(packageName: String): ApplicationInfo = ApplicationInfo().apply {
        this.packageName = packageName
        flags = ApplicationInfo.FLAG_SYSTEM
        val stub = "/system/app/$packageName/$packageName.apk"
        sourceDir = stub
        publicSourceDir = stub
    }

    private fun currentApplication(): Application? = runCatching {
        Class.forName("android.app.ActivityThread").getMethod("currentApplication").invoke(null) as? Application
    }.getOrNull()

    private fun currentProcessName(): String? = runCatching { Application.getProcessName() }.getOrNull()
}

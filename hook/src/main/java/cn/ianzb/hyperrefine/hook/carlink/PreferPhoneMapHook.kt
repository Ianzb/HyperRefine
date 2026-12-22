package cn.ianzb.hyperrefine.hook.carlink

import android.content.Context
import android.content.pm.PackageManager
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 强制优先使用手机版地图。
 *
 * - 候选地图列表：手机版地图已安装时移除对应车机版候选；
 * - 启动映射 Activity：映射到手机版地图且已安装时替换包名。
 */
class PreferPhoneMapHook : BaseHook() {

    override val key: String = CarLinkKeys.PREFER_PHONE_MAP

    override fun useDexKit(): Boolean = true

    private lateinit var getInstalledMapAppsMethod: Method
    private lateinit var startActivityMethod: Method

    override fun initDexKit(): Boolean {
        val mapListClass = requiredMember<Class<*>>("map_list_class") { bridge ->
            bridge.findClass {
                matcher { usingStrings("getSupportMediaPkg") }
            }.singleOrNull() ?: throw IllegalStateException("$tag: map list class not found")
        }
        getInstalledMapAppsMethod = Reflect.findMethod(mapListClass, "f", Context::class.java)
        check(
            Modifier.isStatic(getInstalledMapAppsMethod.modifiers) &&
                List::class.java.isAssignableFrom(getInstalledMapAppsMethod.returnType)
        ) {
            "$tag: unexpected map list method signature"
        }

        startActivityMethod = requiredMember<Method>("map_start_activity") { bridge ->
            bridge.findMethod {
                matcher {
                    usingStrings(
                        "startActivity activity success",
                        "startActivity fullscreen and start BaiduMap",
                    )
                    returnType("void")
                    paramCount(7)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: map startActivity method not found")
        }
        check(
            !Modifier.isStatic(startActivityMethod.modifiers) &&
                startActivityMethod.returnType == Void.TYPE &&
                startActivityMethod.parameterCount == 7 &&
                startActivityMethod.parameterTypes[0] == Context::class.java &&
                startActivityMethod.parameterTypes[3] == String::class.java
        ) {
            "$tag: unexpected map startActivity signature"
        }
        return true
    }

    override fun init() {
        HookHelper.hookAfter(getInstalledMapAppsMethod) { param ->
            runCatching {
                val context = param.args.getOrNull(0) as? Context ?: return@runCatching
                val result = param.result as? List<*> ?: return@runCatching
                if (result.any { it !is String }) return@runCatching
                val candidates = result.map { it as String }
                val filtered = PhoneMapPolicy.filterCandidates(candidates) { packageName ->
                    isInstalled(context, packageName)
                }
                if (filtered !== candidates) {
                    param.setResultValue(ArrayList(filtered))
                }
            }.onFailure { HookHelper.log("$tag: filter map candidates failed", it) }
        }

        HookHelper.hookBefore(startActivityMethod) { param ->
            runCatching {
                val context = param.args.getOrNull(0) as? Context ?: return@runCatching
                val packageName = param.args.getOrNull(3) as? String ?: return@runCatching
                val redirect = PhoneMapPolicy.redirectPackage(packageName) { candidate ->
                    isInstalled(context, candidate)
                } ?: return@runCatching
                param.setArg(3, redirect)
            }.onFailure { HookHelper.log("$tag: redirect map package failed", it) }
        }
    }

    private fun isInstalled(context: Context, packageName: String): Boolean =
        try {
            context.packageManager.getApplicationInfo(
                packageName,
                PackageManager.ApplicationInfoFlags.of(0L),
            )
            true
        } catch (_: PackageManager.NameNotFoundException) {
            false
        } catch (t: Exception) {
            HookHelper.log("$tag: check map package failed: $packageName", t)
            false
        }
}

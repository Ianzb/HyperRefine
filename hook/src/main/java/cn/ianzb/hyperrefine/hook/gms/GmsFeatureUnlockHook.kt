package cn.ianzb.hyperrefine.hook.gms

import android.content.pm.FeatureInfo
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.findClassOrNull
import java.lang.reflect.Array as ReflectArray

/**
 * 进程内解除国行 GMS 功能限制。
 *
 * 仅在 `com.google.android.gms` 进程拦截 `ApplicationPackageManager` 的系统特性查询：
 * - `hasSystemFeature(String, ...)` 对两个国行受限 feature 返回 false；
 * - `getSystemAvailableFeatures()` 过滤对应 `FeatureInfo`，并保持返回数组的 `FeatureInfo[]` 类型。
 *
 * 不修改系统特性注册表，其他应用进程看到的特性保持不变。
 */
class GmsFeatureUnlockHook : BaseHook() {

    override val key: String = GmsUnlockKeys.UNLOCK_FEATURES

    override fun init() {
        val packageManagerClass = findClassOrNull("android.app.ApplicationPackageManager", target.classLoader)
            ?: throw IllegalStateException("$tag: ApplicationPackageManager not found")

        val featureMethods = packageManagerClass.declaredMethods.filter { method ->
            method.name == "hasSystemFeature" &&
                method.parameterTypes.firstOrNull() == String::class.java &&
                method.returnType == Boolean::class.javaPrimitiveType
        }
        check(featureMethods.isNotEmpty()) { "$tag: hasSystemFeature methods not found" }

        val listMethods = packageManagerClass.declaredMethods.filter { method ->
            method.name == "getSystemAvailableFeatures" && method.parameterCount == 0
        }
        check(listMethods.isNotEmpty()) { "$tag: getSystemAvailableFeatures not found" }

        featureMethods.forEach { method ->
            runCatching { HookHelper.deoptimize(method) }
            HookHelper.intercept(method) { chain ->
                val name = chain.args.getOrNull(0) as? String
                if (GmsUnlockPolicy.shouldHideFeature(isEnabled(), name)) {
                    false
                } else {
                    chain.proceed()
                }
            }
        }

        listMethods.forEach { method ->
            runCatching { HookHelper.deoptimize(method) }
            HookHelper.intercept(method) { chain ->
                val result = chain.proceed()
                if (!isEnabled()) return@intercept result
                filterFeatureArray(result) ?: result
            }
        }
    }

    private fun isEnabled(): Boolean =
        runCatching { HookPrefs.getBoolean(key, false) }.getOrDefault(false)

    private fun filterFeatureArray(result: Any?): Any? = runCatching {
        val features = result as? Array<*> ?: return@runCatching null
        var removed = false
        val kept = ArrayList<Any?>(features.size)
        for (feature in features) {
            val name = (feature as? FeatureInfo)?.name
            if (GmsUnlockPolicy.shouldFilterFeatureInfo(true, name)) {
                removed = true
            } else {
                kept.add(feature)
            }
        }
        if (!removed) return@runCatching null
        val componentType = result.javaClass.componentType ?: return@runCatching null
        val typed = ReflectArray.newInstance(componentType, kept.size)
        kept.forEachIndexed { index, feature -> ReflectArray.set(typed, index, feature) }
        typed
    }.onFailure {
        HookHelper.log("$tag: filter getSystemAvailableFeatures failed", it)
    }.getOrNull()
}

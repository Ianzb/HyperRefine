package cn.ianzb.hyperrefine.hook.thememanager

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 解除未登录下载数量限制：将匿名资源计数固定为 1，使详情页跳过 10 个上限校验。
 *
 * 通过 DexKit 按匿名资源文件名定位计数类与计数方法，锚点缺失时安装失败。
 */
class AllowAnonymousDownloadMoreHook : BaseHook() {

    override val key: String = ThemeManagerKeys.ALLOW_DOWNLOAD_MORE

    override fun useDexKit(): Boolean = true

    private var countMethod: Method? = null

    override fun initDexKit(): Boolean {
        val counterClass = requiredMember<Class<*>>("anonymous_use_counter_class") { bridge ->
            bridge.findClass {
                matcher { usingStrings(ANONYMOUS_USE_MARKER) }
            }.singleOrNull()
                ?: throw NoSuchElementException("$tag: anonymous use counter class not found")
        }
        val method = requiredMember<Method>("anonymous_use_count_method") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass(counterClass)
                    paramCount = 0
                    returnType = "int"
                    addInvoke(KV_SIZE_INVOKE)
                }
            }.singleOrNull()
                ?: throw NoSuchMethodException("$tag: anonymous use count method not found")
        }
        check(
            !Modifier.isStatic(method.modifiers) &&
                method.returnType == Int::class.javaPrimitiveType &&
                method.parameterCount == 0
        ) { "$tag: unexpected anonymous use count signature" }
        countMethod = method
        return true
    }

    override fun init() {
        val method = checkNotNull(countMethod) { "$tag: count method not resolved" }
        HookHelper.hookBefore(method) { param ->
            try {
                if (HookPrefs.getBoolean(key, false)) param.setResultValue(FORCED_COUNT)
            } catch (t: Throwable) {
                HookHelper.log("$tag: override anonymous count failed", t)
            }
        }
    }

    private companion object {
        const val ANONYMOUS_USE_MARKER = "anonymous_use_resources"
        const val KV_SIZE_INVOKE =
            "Lcom/android/thememanager/basemodule/utils/kvpreference/KVPreference;->size()I"
        const val FORCED_COUNT = 1
    }
}

package cn.ianzb.hyperrefine.hook.mediaeditor

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Constructor
import java.lang.reflect.Modifier

/**
 * 解锁 AIGC 功能：将 `AISupportItem` 的机型支持列表改为通配符 `*`，并清空不支持列表。
 *
 * 当前版本类名已混淆，通过 `toString` 特征串 `AISupportItem(module=` 定位数据类，
 * 并校验其 4 参构造器 `(String module, String url, List list, List unSupport)`；
 * 锚点缺失或签名不符时安装失败，保持宿主原判定。
 */
class UnlockAigcHook : BaseHook() {

    override val key: String = MediaEditorKeys.UNLOCK_AIGC

    override fun useDexKit(): Boolean = true

    private var constructor: Constructor<*>? = null

    override fun initDexKit(): Boolean {
        val clazz = requiredMember<Class<*>>("aigc_support_item_class") { bridge ->
            bridge.findClass {
                matcher { usingStrings(AIGC_TO_STRING_MARKER) }
            }.singleOrNull()
                ?: throw NoSuchElementException("$tag: AISupportItem class not found")
        }
        val ctor = clazz.declaredConstructors.singleOrNull { candidate ->
            val types = candidate.parameterTypes
            types.size == 4 &&
                types[0] == String::class.java &&
                types[1] == String::class.java &&
                types[2] == List::class.java &&
                types[3] == List::class.java
        } ?: throw NoSuchMethodException("$tag: AISupportItem constructor not found")
        check(Modifier.isPublic(ctor.modifiers)) {
            "$tag: unexpected AISupportItem constructor modifiers"
        }
        constructor = ctor
        return true
    }

    override fun init() {
        val ctor = checkNotNull(constructor) { "$tag: AISupportItem constructor not resolved" }
        HookHelper.hookBefore(ctor) { param ->
            try {
                if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                val supported = listOf("*")
                val unsupported = emptyList<String>()
                param.setArg(2, supported)
                param.setArg(3, unsupported)
            } catch (t: Throwable) {
                HookHelper.log("$tag: AISupportItem override failed", t)
            }
        }
    }

    private companion object {
        const val AIGC_TO_STRING_MARKER = "AISupportItem(module="
    }
}

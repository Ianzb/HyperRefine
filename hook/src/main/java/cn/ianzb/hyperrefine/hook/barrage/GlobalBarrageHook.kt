package cn.ianzb.hyperrefine.hook.barrage

import android.content.ContentResolver
import android.provider.Settings
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

class GlobalBarrageHook : BaseHook() {

    override val key: String = BarrageKeys.GLOBAL_ENABLE

    override fun init() {
        val getIntMethods = Settings.Secure::class.java.declaredMethods.filter {
            it.name == "getInt" &&
                it.parameterTypes.size >= 2 &&
                it.parameterTypes[0] == ContentResolver::class.java &&
                it.parameterTypes[1] == String::class.java &&
                it.returnType == Int::class.javaPrimitiveType
        }
        check(getIntMethods.isNotEmpty()) { "$tag: Settings.Secure.getInt not found" }

        getIntMethods.forEach { method ->
            HookHelper.hookAfter(method) { param ->
                if (param.args.getOrNull(1) != "gb_boosting") return@hookAfter
                if ((param.result as? Int) == 1) return@hookAfter
                val resolver = param.args.getOrNull(0) as? ContentResolver ?: return@hookAfter
                val updated = runCatching {
                    Settings.Secure.putInt(resolver, "gb_boosting", 1)
                    true
                }.onFailure { error ->
                    HookHelper.log("$tag: write gb_boosting failed", error)
                }.getOrDefault(false)
                if (updated) param.setResultValue(1)
            }
        }
    }
}

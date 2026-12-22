package cn.ianzb.hyperrefine.hook.updater

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper

class UpdaterDisableOtaValidationHook : BaseHook() {
    override val key: String get() = UpdaterKeys.DISABLE_OTA_VALIDATION

    override fun init() {
        val featureParser = UpdaterReflection.requireClass(
            "miui.util.FeatureParser",
            target.classLoader,
        )
        val hasFeature = UpdaterReflection.requireMethod(
            featureParser,
            "hasFeature",
            Boolean::class.javaPrimitiveType!!,
            listOf(String::class.java, Int::class.javaPrimitiveType!!),
            static = true,
        )
        HookHelper.hookBefore(hasFeature) { param ->
            try {
                if (param.args.size != 2) return@hookBefore
                val feature = param.args[0] as? String ?: return@hookBefore
                if (feature != OTA_VALIDATE_FEATURE || param.args[1] !is Int) return@hookBefore
                param.setResultValue(false)
            } catch (t: Throwable) {
                HookHelper.log("$tag: OTA validation feature hook failed", t)
            }
        }
    }

    private companion object {
        const val OTA_VALIDATE_FEATURE = "support_ota_validate"
    }
}

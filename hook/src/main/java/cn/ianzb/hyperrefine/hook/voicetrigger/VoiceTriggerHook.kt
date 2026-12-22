package cn.ianzb.hyperrefine.hook.voicetrigger

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

class VoiceTriggerHook : BaseHook() {

    override val key: String = VoiceTriggerKeys.BYPASS_LEGAL_CHECK

    override fun init() {
        val loader = target.classLoader
        val legalHelper = Reflect.findClass("v0.y", loader)
        val checkLegal = Reflect.findMethod(
            legalHelper,
            "a",
            String::class.java,
            Context::class.java,
        )
        check(
            Modifier.isStatic(checkLegal.modifiers) &&
                checkLegal.returnType == String::class.java
        ) { "$tag: unexpected legal check signature" }

        val networkHelper = Reflect.findClass("v0.z", loader)
        val checkNetwork = Reflect.findMethod(networkHelper, "c", Context::class.java)
        check(
            Modifier.isStatic(checkNetwork.modifiers) &&
                checkNetwork.returnType == Boolean::class.javaPrimitiveType
        ) { "$tag: unexpected network check signature" }

        HookHelper.hookBefore(checkLegal) { param ->
            val percent = VoiceTriggerPolicy.clampAccuracy(
                HookPrefs.getIntFlexible(
                    VoiceTriggerKeys.ACCURACY_PERCENT,
                    VoiceTriggerKeys.DEFAULT_ACCURACY,
                )
            )
            param.setResultValue(VoiceTriggerPolicy.responseJson(percent))
        }
        HookHelper.hookBefore(checkNetwork) { param -> param.setResultValue(true) }
    }
}

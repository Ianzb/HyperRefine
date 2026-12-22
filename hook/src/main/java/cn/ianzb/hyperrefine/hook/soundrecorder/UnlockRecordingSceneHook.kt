package cn.ianzb.hyperrefine.hook.soundrecorder

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect

object RecordingScenePolicy {
    val SCENE_KEYS: Set<String> = setOf(
        "support_record_param",
        "support_hd_record_param",
        "support_stereo_record",
    )

    fun shouldForceEnabled(key: String?): Boolean = key in SCENE_KEYS
}

class UnlockRecordingSceneHook : BaseHook() {

    override val key: String = SoundRecorderKeys.UNLOCK_RECORDING_SCENE

    override fun init() {
        val parser = Reflect.findClass("miui.util.FeatureParser", target.classLoader)
        val getBoolean = Reflect.findMethod(
            parser,
            "getBoolean",
            String::class.java,
            Boolean::class.javaPrimitiveType!!,
        )
        HookHelper.hookBefore(getBoolean) { param ->
            val featureKey = param.args.getOrNull(0) as? String ?: return@hookBefore
            if (RecordingScenePolicy.shouldForceEnabled(featureKey)) {
                param.setResultValue(true)
            }
        }
    }
}

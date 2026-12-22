package cn.ianzb.hyperrefine.hook.nfc

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

/**
 * 禁止 NFC 提示音播放。
 *
 * 只拦截声音播放方法 `NfcService.playSound(int)`，不触碰 NFC 业务回调与声音资源初始化；
 * 锚点缺失时安装阶段抛出异常，由加载器标记失败并保持 NFC 原样。
 */
class DisableSoundHook : BaseHook() {

    override val key: String = NfcKeys.DISABLE_SOUND

    override fun init() {
        val clazz = Reflect.findClass("com.android.nfc.NfcService", target.classLoader)
        val playSound = Reflect.findMethod(
            clazz,
            "playSound",
            Int::class.javaPrimitiveType!!,
        )
        check(
            !Modifier.isStatic(playSound.modifiers) &&
                playSound.returnType == Void.TYPE &&
                playSound.parameterTypes.size == 1 &&
                playSound.parameterTypes[0] == Int::class.javaPrimitiveType
        ) { "$tag: unexpected playSound signature" }

        HookHelper.hookBefore(playSound) { param ->
            try {
                if (HookPrefs.getBoolean(key, false)) param.setResultValue(null)
            } catch (t: Throwable) {
                HookHelper.log("$tag: playSound failed", t)
            }
        }
    }
}

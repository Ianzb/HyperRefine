package cn.ianzb.hyperrefine.hook.screenrecorder

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 解锁更多录音音源（系统声音/麦克风组合）。
 *
 * DexKit 锚点：
 * - `ro.vendor.audio.playbackcapture.screen` 静态无参布尔门禁；
 * - `ro.vendor.audio.screenrecorder.bothrecord` 静态无参整型门禁；
 * - 使用 `This phone isn't support InnerSUBMIXRecord` 字符串的静态单参（Context）布尔回环能力检测。
 * 三处锚点必须全部解析并校验通过后才挂载；开关开启时分别返回 true、1、true。
 */
class ScreenRecorderUnlockAudioSourcesHook : BaseHook() {

    override val key: String = ScreenRecorderKeys.UNLOCK_AUDIO_SOURCES

    override fun useDexKit(): Boolean = true

    private var playbackGateMethod: Method? = null
    private var bothRecordGateMethod: Method? = null
    private var loopbackCapabilityMethod: Method? = null

    @Volatile
    private var active = false

    override fun initDexKit(): Boolean {
        val playbackGate = requiredMember<Method>("playback_capture_gate") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("ro.vendor.audio.playbackcapture.screen")
                    returnType("boolean")
                    paramCount(0)
                    modifiers(Modifier.PUBLIC or Modifier.STATIC)
                }
            }.singleOrNull()
                ?: throw IllegalStateException("$tag: playback capture gate not found")
        }
        val bothRecordGate = requiredMember<Method>("both_record_gate") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("ro.vendor.audio.screenrecorder.bothrecord")
                    returnType("int")
                    paramCount(0)
                    modifiers(Modifier.PUBLIC or Modifier.STATIC)
                }
            }.singleOrNull()
                ?: throw IllegalStateException("$tag: both-record gate not found")
        }
        val loopbackCapability = requiredMember<Method>("loopback_capability") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("This phone isn't support InnerSUBMIXRecord")
                    returnType("boolean")
                    paramCount(1)
                    paramTypes(Context::class.java)
                    modifiers(Modifier.PUBLIC or Modifier.STATIC)
                }
            }.singleOrNull()
                ?: throw IllegalStateException("$tag: loopback capability method not found")
        }
        validatePlaybackGate(playbackGate)
        validateBothRecordGate(bothRecordGate)
        validateLoopbackCapability(loopbackCapability)
        playbackGateMethod = playbackGate
        bothRecordGateMethod = bothRecordGate
        loopbackCapabilityMethod = loopbackCapability
        return true
    }

    override fun init() {
        val playbackGate = playbackGateMethod
            ?: throw IllegalStateException("$tag: playback capture gate not resolved")
        val bothRecordGate = bothRecordGateMethod
            ?: throw IllegalStateException("$tag: both-record gate not resolved")
        val loopbackCapability = loopbackCapabilityMethod
            ?: throw IllegalStateException("$tag: loopback capability not resolved")
        validatePlaybackGate(playbackGate)
        validateBothRecordGate(bothRecordGate)
        validateLoopbackCapability(loopbackCapability)

        HookHelper.hookBefore(playbackGate) { param ->
            if (!active) return@hookBefore
            try {
                if (param.args.isNotEmpty()) return@hookBefore
                if (HookPrefs.getBoolean(key, false)) param.setResultValue(true)
            } catch (t: Throwable) {
                HookHelper.log("$tag: playback capture gate hook failed", t)
            }
        }
        HookHelper.hookBefore(bothRecordGate) { param ->
            if (!active) return@hookBefore
            try {
                if (param.args.isNotEmpty()) return@hookBefore
                if (HookPrefs.getBoolean(key, false)) param.setResultValue(1)
            } catch (t: Throwable) {
                HookHelper.log("$tag: both-record gate hook failed", t)
            }
        }
        HookHelper.hookBefore(loopbackCapability) { param ->
            if (!active) return@hookBefore
            try {
                if (param.args.size != 1 || param.args[0] !is Context) return@hookBefore
                if (HookPrefs.getBoolean(key, false)) param.setResultValue(true)
            } catch (t: Throwable) {
                HookHelper.log("$tag: loopback capability hook failed", t)
            }
        }
        active = true
    }

    private fun validatePlaybackGate(method: Method) {
        validateCommon(method, "playback capture gate")
        check(method.returnType == Boolean::class.javaPrimitiveType && method.parameterCount == 0) {
            "$tag: unexpected playback capture gate signature: ${method.declaringClass.name}.${method.name}"
        }
    }

    private fun validateBothRecordGate(method: Method) {
        validateCommon(method, "both-record gate")
        check(method.returnType == Int::class.javaPrimitiveType && method.parameterCount == 0) {
            "$tag: unexpected both-record gate signature: ${method.declaringClass.name}.${method.name}"
        }
    }

    private fun validateLoopbackCapability(method: Method) {
        validateCommon(method, "loopback capability")
        check(
            method.returnType == Boolean::class.javaPrimitiveType &&
                method.parameterCount == 1 &&
                method.parameterTypes[0] == Context::class.java,
        ) {
            "$tag: unexpected loopback capability signature: ${method.declaringClass.name}.${method.name}"
        }
    }

    private fun validateCommon(method: Method, label: String) {
        check(
            Modifier.isPublic(method.modifiers) &&
                Modifier.isStatic(method.modifiers) &&
                !Modifier.isAbstract(method.modifiers) &&
                !Modifier.isNative(method.modifiers) &&
                !method.isBridge &&
                !method.isSynthetic,
        ) {
            "$tag: unexpected $label modifiers: ${method.declaringClass.name}.${method.name}"
        }
        method.isAccessible = true
    }
}

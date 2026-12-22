package cn.ianzb.hyperrefine.hook.screenrecorder

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.passkey.UnsafeField
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 扩展录屏帧率与码率选项。
 *
 * DexKit 锚点：
 * - 帧率档位生成方法：唯一使用 `Error when set frame value, maxValue = ` 字符串、静态无返回值双参方法；
 * - 码率档位生成方法：唯一使用 `defaultBitRate = ` 字符串、静态无返回值双参方法。
 * 只扩展同一类中内容精确等于基础档位数组的静态 final int[] 字段，写入后回读校验，失败则回滚并中止。
 * 运行时仅在开关开启且硬件编码器/屏幕刷新率探测成功时提高方法上限参数，不支持的硬件保持原上限。
 */
class ScreenRecorderExtendedConfigHook : BaseHook() {

    override val key: String = ScreenRecorderKeys.EXTENDED_FPS_BITRATE

    override fun useDexKit(): Boolean = true

    private var frameMethod: Method? = null
    private var bitrateMethod: Method? = null

    @Volatile
    private var active = false

    override fun initDexKit(): Boolean {
        val frame = requiredMember<Method>("frame_preset_builder") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("Error when set frame value, maxValue = ")
                    returnType("void")
                    paramCount(2)
                    modifiers(Modifier.STATIC)
                }
            }.singleOrNull()
                ?: throw IllegalStateException("$tag: frame preset builder not found")
        }
        val bitrate = requiredMember<Method>("bitrate_preset_builder") { bridge ->
            bridge.findMethod {
                matcher {
                    usingEqStrings("defaultBitRate = ")
                    returnType("void")
                    paramCount(2)
                    modifiers(Modifier.STATIC)
                }
            }.singleOrNull()
                ?: throw IllegalStateException("$tag: bitrate preset builder not found")
        }
        validateBuilder(frame, "frame")
        validateBuilder(bitrate, "bitrate")
        check(frame.declaringClass == bitrate.declaringClass) {
            "$tag: frame and bitrate builders are not in the same class"
        }
        frameMethod = frame
        bitrateMethod = bitrate
        return true
    }

    override fun init() {
        val frame = frameMethod ?: throw IllegalStateException("$tag: frame preset builder not resolved")
        val bitrate = bitrateMethod ?: throw IllegalStateException("$tag: bitrate preset builder not resolved")
        validateBuilder(frame, "frame")
        validateBuilder(bitrate, "bitrate")
        val configClass = frame.declaringClass
        check(configClass == bitrate.declaringClass) {
            "$tag: frame and bitrate builders are not in the same class"
        }

        val appClass = ScreenRecorderReflection.requireClass(
            "com.miui.screenrecorder.ScreenRecorderApplication",
            target.classLoader,
        )
        val getContext = ScreenRecorderReflection.requireMethod(
            appClass,
            "h",
            Context::class.java,
            static = true,
            public = true,
        )

        var fpsField: Field? = null
        var bitrateField: Field? = null
        for (field in configClass.declaredFields) {
            if (!Modifier.isStatic(field.modifiers) ||
                !Modifier.isFinal(field.modifiers) ||
                field.type != IntArray::class.java
            ) {
                continue
            }
            field.isAccessible = true
            val values = field.get(null) as? IntArray ?: continue
            if (ScreenRecorderConfigPolicy.isBaseFpsPreset(values)) {
                check(fpsField == null) { "$tag: multiple frame preset fields found" }
                fpsField = field
            }
            if (ScreenRecorderConfigPolicy.isBaseBitratePreset(values)) {
                check(bitrateField == null) { "$tag: multiple bitrate preset fields found" }
                bitrateField = field
            }
        }
        val baseFpsField = fpsField ?: throw IllegalStateException("$tag: frame preset field not found")
        val baseBitrateField = bitrateField ?: throw IllegalStateException("$tag: bitrate preset field not found")
        check(baseFpsField !== baseBitrateField) { "$tag: frame and bitrate preset fields collide" }

        val originalFps = baseFpsField.get(null) as? IntArray
            ?: throw IllegalStateException("$tag: frame preset field unreadable")
        val originalBitrate = baseBitrateField.get(null) as? IntArray
            ?: throw IllegalStateException("$tag: bitrate preset field unreadable")
        check(ScreenRecorderConfigPolicy.isBaseFpsPreset(originalFps)) {
            "$tag: frame preset changed before patch"
        }
        check(ScreenRecorderConfigPolicy.isBaseBitratePreset(originalBitrate)) {
            "$tag: bitrate preset changed before patch"
        }

        val extendedFps = ScreenRecorderConfigPolicy.EXTENDED_FPS_PRESET.copyOf()
        val extendedBitrate = ScreenRecorderConfigPolicy.EXTENDED_BITRATE_PRESET.copyOf()
        val probe = ScreenRecorderHardwareProbe {
            runCatching { getContext.invoke(null) as? Context }.getOrNull()
        }

        try {
            setPresetArray(baseFpsField, extendedFps)
            setPresetArray(baseBitrateField, extendedBitrate)
            HookHelper.hookBefore(frame) { param ->
                if (!active) return@hookBefore
                try {
                    if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                    val args = param.args
                    if (args.size != 2 || args[0] !is Int || args[1] !is Int) return@hookBefore
                    val originalMax = args[0] as Int
                    val limits = probe.probe() ?: return@hookBefore
                    val extendedMax = ScreenRecorderConfigPolicy.effectiveFpsMax(originalMax, limits.maxFps)
                    if (extendedMax > originalMax) param.setArg(0, extendedMax)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: frame preset hook failed", t)
                }
            }
            HookHelper.hookBefore(bitrate) { param ->
                if (!active) return@hookBefore
                try {
                    if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                    val args = param.args
                    if (args.size != 2 || args[0] !is Int || args[1] !is Int) return@hookBefore
                    val originalMax = args[0] as Int
                    val limits = probe.probe() ?: return@hookBefore
                    val extendedMax = ScreenRecorderConfigPolicy.effectiveBitrateMax(
                        originalMax,
                        limits.maxBitrateMbps,
                    )
                    if (extendedMax > originalMax) param.setArg(0, extendedMax)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: bitrate preset hook failed", t)
                }
            }
            active = true
        } catch (t: Throwable) {
            active = false
            restorePresetArray(baseFpsField, originalFps)
            restorePresetArray(baseBitrateField, originalBitrate)
            throw t
        }
    }

    private fun validateBuilder(method: Method, label: String) {
        check(
            Modifier.isStatic(method.modifiers) &&
                method.returnType == Void.TYPE &&
                method.parameterCount == 2 &&
                method.parameterTypes[0] == Int::class.javaPrimitiveType &&
                method.parameterTypes[1] == Int::class.javaPrimitiveType &&
                !Modifier.isAbstract(method.modifiers) &&
                !Modifier.isNative(method.modifiers) &&
                !method.isBridge &&
                !method.isSynthetic,
        ) {
            "$tag: unexpected $label preset builder signature: ${method.declaringClass.name}.${method.name}"
        }
        method.isAccessible = true
    }

    private fun setPresetArray(field: Field, value: IntArray) {
        val written = UnsafeField.setObject(field, null, value)
        if (!written) {
            throw IllegalStateException("$tag: failed to patch preset field ${field.name}")
        }
        val actual = field.get(null) as? IntArray
        if (actual == null || !actual.contentEquals(value)) {
            throw IllegalStateException("$tag: preset field patch not persisted: ${field.name}")
        }
    }

    private fun restorePresetArray(field: Field, original: IntArray) {
        runCatching {
            val written = UnsafeField.setObject(field, null, original)
            val actual = field.get(null) as? IntArray
            if (!written || actual == null || !actual.contentEquals(original)) {
                HookHelper.log("$tag: preset field restore verification failed: ${field.name}")
            }
        }.onFailure { HookHelper.log("$tag: preset field restore failed: ${field.name}", it) }
    }
}

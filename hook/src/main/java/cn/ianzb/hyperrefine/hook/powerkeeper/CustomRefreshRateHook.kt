package cn.ianzb.hyperrefine.hook.powerkeeper

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 自定义高刷新率应用。
 *
 * 云端/本地配置刷新时会把自定义高刷开关写回 `false`，智能刷新率模式还会绕过自定义应用表；
 * 这里保持开关解析结果恒为开启，并在前台应用命中配置列表时把刷新率提升到设备支持且
 * 不超过用户选择上限的最高档。列表在回调中动态读取。
 */
class CustomRefreshRateHook : BaseHook() {

    override val key: String = PowerKeeperKeys.CUSTOM_REFRESH_RATE

    override fun useDexKit(): Boolean = true

    private var parseSwitchMethod: Method? = null
    private var setScreenEffectMethod: Method? = null

    override fun initDexKit(): Boolean {
        val parseSwitch = requiredMember<Method>("parse_custom_mode_switch") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass(DISPLAY_FRAME_SETTING)
                    name("parseCustomModeSwitchFromDb", StringMatchType.Equals)
                    paramTypes(String::class.java)
                    returnType(Void.TYPE)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: parseCustomModeSwitchFromDb not found")
        }
        validateDisplayFrameMethod(parseSwitch, "parseCustomModeSwitchFromDb", String::class.java)

        val setScreenEffect = requiredMember<Method>("set_screen_effect") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass(DISPLAY_FRAME_SETTING)
                    name("setScreenEffect", StringMatchType.Equals)
                    paramTypes(
                        String::class.java,
                        Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                    )
                    returnType(Void.TYPE)
                }
            }.singleOrNull() ?: throw NoSuchMethodException("$tag: setScreenEffect(String,int,int) not found")
        }
        validateDisplayFrameMethod(
            setScreenEffect,
            "setScreenEffect",
            String::class.java,
            Int::class.javaPrimitiveType!!,
            Int::class.javaPrimitiveType!!,
        )

        parseSwitchMethod = parseSwitch
        setScreenEffectMethod = setScreenEffect
        return true
    }

    override fun init() {
        val parseSwitch = parseSwitchMethod ?: error("$tag: parse switch method not initialized")
        val setScreenEffect = setScreenEffectMethod ?: error("$tag: set screen effect method not initialized")
        val displayFrameClass = parseSwitch.declaringClass
        check(setScreenEffect.declaringClass == displayFrameClass) {
            "$tag: unexpected setScreenEffect declaring class"
        }

        val maxSupportField = Reflect.findField(displayFrameClass, "MAX_SUPPORT_FPS")
        check(
            !Modifier.isStatic(maxSupportField.modifiers) &&
                maxSupportField.type == Int::class.javaPrimitiveType
        ) { "$tag: unexpected MAX_SUPPORT_FPS field" }
        val userFpsField = Reflect.findField(displayFrameClass, "mUserFps")
        check(
            !Modifier.isStatic(userFpsField.modifiers) &&
                userFpsField.type == Int::class.javaPrimitiveType
        ) { "$tag: unexpected mUserFps field" }
        maxSupportField.isAccessible = true
        userFpsField.isAccessible = true

        // 所有锚点与字段校验通过后再安装回调。
        HookHelper.hookBefore(parseSwitch) { param ->
            try {
                val args = param.args
                if (args.size != 1) {
                    HookHelper.log("$tag: unexpected parseCustomModeSwitchFromDb arg count=${args.size}")
                    return@hookBefore
                }
                when (val value = args[0]) {
                    null -> param.setArg(0, CUSTOM_MODE_ENABLED)
                    is String -> if (value != CUSTOM_MODE_ENABLED) param.setArg(0, CUSTOM_MODE_ENABLED)
                    else -> HookHelper.log("$tag: unexpected parseCustomModeSwitchFromDb arg=${value.javaClass.name}")
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: parseCustomModeSwitchFromDb failed", t)
            }
        }

        HookHelper.hookBefore(setScreenEffect) { param ->
            try {
                val args = param.args
                if (args.size != 3) {
                    HookHelper.log("$tag: unexpected setScreenEffect arg count=${args.size}")
                    return@hookBefore
                }
                val pkg = args[0] as? String
                val currentFps = args[1] as? Int
                val cookie = args[2] as? Int
                if (pkg == null || currentFps == null || cookie == null) {
                    HookHelper.log("$tag: unexpected setScreenEffect args")
                    return@hookBefore
                }
                val raw = HookPrefs.getString(PowerKeeperKeys.CUSTOM_REFRESH_RATE_APPS, "") ?: ""
                if (pkg !in RefreshRateAppsPolicy.parsePackages(raw)) return@hookBefore
                val instance = param.thisObject ?: return@hookBefore
                val targetFps = RefreshRateAppsPolicy.resolveTargetFps(
                    currentFps = currentFps,
                    maxSupportedFps = maxSupportField.getInt(instance),
                    userMaxFps = userFpsField.getInt(instance),
                ) ?: return@hookBefore
                param.setArg(1, targetFps)
            } catch (t: Throwable) {
                HookHelper.log("$tag: setScreenEffect failed", t)
            }
        }
    }

    private fun validateDisplayFrameMethod(method: Method, name: String, vararg params: Class<*>) {
        check(!Modifier.isStatic(method.modifiers)) { "$tag: unexpected static $name" }
        check(method.returnType == Void.TYPE) { "$tag: unexpected $name return type=${method.returnType.name}" }
        check(method.parameterTypes.toList() == params.toList()) {
            "$tag: unexpected $name parameter types=${method.parameterTypes.map { it.name }}"
        }
    }

    private companion object {
        const val DISPLAY_FRAME_SETTING = "com.miui.powerkeeper.statemachine.DisplayFrameSetting"
        const val CUSTOM_MODE_ENABLED = "{\"fucSwitch\":\"true\"}"
    }
}

package cn.ianzb.hyperrefine.hook.thememanager

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import org.luckypray.dexkit.query.enums.StringMatchType
import org.luckypray.dexkit.result.MethodData
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 解锁主题壁纸中的 AI 壁纸入口：将基于机型白名单的设备判定改为恒真。
 *
 * 通过 `enable_video_depth` 资源串定位相关类，再匹配调用 `Set.contains` 的无参布尔判定方法。
 */
class UnlockAiWallpaperHook : BaseHook() {

    override val key: String = ThemeManagerKeys.UNLOCK_AI_WALLPAPER

    override fun useDexKit(): Boolean = true

    private var deviceChecks: List<Method> = emptyList()

    override fun initDexKit(): Boolean {
        deviceChecks = requiredMemberList<Method>("ai_wallpaper_device_checks") { bridge ->
            val classes = bridge.findClass {
                matcher {
                    addUsingString(AI_DEVICE_MARKER, StringMatchType.Contains)
                }
            }
            if (classes.isEmpty()) return@requiredMemberList emptyList<MethodData>()
            bridge.findMethod {
                searchInClass(classes)
                matcher {
                    addInvoke(SET_CONTAINS_INVOKE)
                    paramCount = 0
                    returnType = "boolean"
                }
            }
        }
        deviceChecks.forEach { method ->
            check(
                Modifier.isStatic(method.modifiers) &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 0
            ) { "$tag: unexpected AI wallpaper device check: ${method.name}" }
        }
        return true
    }

    override fun init() {
        check(deviceChecks.isNotEmpty()) { "$tag: no AI wallpaper device checks resolved" }
        deviceChecks.forEach { method ->
            HookHelper.hookBefore(method) { param ->
                try {
                    if (HookPrefs.getBoolean(key, false)) param.setResultValue(true)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: ${method.name} failed", t)
                }
            }
        }
    }

    private companion object {
        const val AI_DEVICE_MARKER = "enable_video_depth"
        const val SET_CONTAINS_INVOKE = "Ljava/util/Set;->contains(Ljava/lang/Object;)Z"
    }
}

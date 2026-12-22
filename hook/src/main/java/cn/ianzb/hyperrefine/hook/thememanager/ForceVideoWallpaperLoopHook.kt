package cn.ianzb.hyperrefine.hook.thememanager

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method

/**
 * 视频壁纸强制循环：将基于文件名 `_&_` / `noLoop` 的循环判定改为恒真。
 *
 * 同时覆盖壁纸应用与历史缩略图两处同构判定；锚点缺失时安装失败。
 */
class ForceVideoWallpaperLoopHook : BaseHook() {

    override val key: String = ThemeManagerKeys.FORCE_VIDEO_WALLPAPER_LOOP

    override fun useDexKit(): Boolean = true

    private var loopCheckMethods: List<Method> = emptyList()

    override fun initDexKit(): Boolean {
        loopCheckMethods = requiredMemberList<Method>("video_wallpaper_loop_checks") { bridge ->
            bridge.findMethod {
                searchPackages(ThemeManagerKeys.TARGET_PACKAGE)
                matcher {
                    usingEqStrings(LOOP_SEPARATOR, NO_LOOP_MARKER)
                    paramCount = 1
                    paramTypes("java.lang.String")
                    returnType = "boolean"
                }
            }
        }
        loopCheckMethods.forEach { method ->
            check(
                method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 1 &&
                    method.parameterTypes[0] == String::class.java
            ) { "$tag: unexpected loop check signature: ${method.name}" }
        }
        return true
    }

    override fun init() {
        check(loopCheckMethods.isNotEmpty()) { "$tag: no loop check methods resolved" }
        loopCheckMethods.forEach { method ->
            HookHelper.hookBefore(method) { param ->
                try {
                    if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                    if (ForceVideoWallpaperLoopPolicy.shouldForceLoop(param.args.getOrNull(0))) {
                        param.setResultValue(true)
                    }
                } catch (t: Throwable) {
                    HookHelper.log("$tag: ${method.name} failed", t)
                }
            }
        }
    }

    private companion object {
        const val LOOP_SEPARATOR = "_&_"
        const val NO_LOOP_MARKER = "noLoop"
    }
}

package cn.ianzb.hyperrefine.hook.aod

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

/**
 * 解锁息屏显示中的 AI 壁纸入口：将 `AIWallPaperManager.isSupportedDevice` 判定改为恒真。
 *
 * 锚点缺失或签名不符时安装失败并保持原判定。
 */
class UnlockAiWallpaperHook : BaseHook() {

    override val key: String = AodKeys.UNLOCK_AI_WALLPAPER

    override fun init() {
        val loader = target.classLoader
        val managerClass = Reflect.findClass(
            "com.miui.keyguard.editor.edit.aiwapper.AIWallPaperManager",
            loader,
        )
        val isSupportedDevice = Reflect.findMethod(managerClass, "isSupportedDevice")
        check(
            !Modifier.isStatic(isSupportedDevice.modifiers) &&
                isSupportedDevice.returnType == Boolean::class.javaPrimitiveType &&
                isSupportedDevice.parameterCount == 0
        ) { "$tag: unexpected isSupportedDevice signature" }

        HookHelper.hookBefore(isSupportedDevice) { param ->
            try {
                if (HookPrefs.getBoolean(key, false)) param.setResultValue(true)
            } catch (t: Throwable) {
                HookHelper.log("$tag: isSupportedDevice failed", t)
            }
        }
    }
}

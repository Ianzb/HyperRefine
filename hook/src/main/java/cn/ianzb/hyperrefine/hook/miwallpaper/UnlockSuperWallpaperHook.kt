package cn.ianzb.hyperrefine.hook.miwallpaper

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.HookParam
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

/**
 * 解锁超级壁纸：改写 `SuperWallpaperUtils` 的设备判定并同步静态开关。
 *
 * 仅在设备实际安装了超级壁纸服务组件时生效；资源未安装时保持应用原判定。
 */
class UnlockSuperWallpaperHook : BaseHook() {

    override val key: String = MiWallpaperKeys.UNLOCK_SUPER_WALLPAPER

    override fun init() {
        val loader = target.classLoader
        val utilsClass = Reflect.findClass("com.miui.superwallpaper.SuperWallpaperUtils", loader)
        val enableSuperWallpaper = Reflect.findMethod(
            utilsClass,
            "enableSuperWallpaper",
            Context::class.java,
        )
        val initEnableMethod = Reflect.findMethod(
            utilsClass,
            "initEnableSuperWallpaper",
            Context::class.java,
        )
        listOf(enableSuperWallpaper, initEnableMethod).forEach { method ->
            check(
                Modifier.isStatic(method.modifiers) &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 1 &&
                    method.parameterTypes[0] == Context::class.java
            ) { "$tag: unexpected ${method.name} signature" }
        }
        val enableField = Reflect.findField(utilsClass, "sEnableSuperWallpaper")
        check(
            Modifier.isStatic(enableField.modifiers) &&
                enableField.type == Boolean::class.javaPrimitiveType
        ) { "$tag: unexpected sEnableSuperWallpaper field" }

        val overrideEnable: (HookParam) -> Unit = { param ->
            try {
                if (HookPrefs.getBoolean(key, false)) {
                    val context = param.args.firstOrNull() as? Context
                    if (context != null &&
                        SuperWallpaperPolicy.shouldUnlock(countInstalledServices(context))
                    ) {
                        enableField.setBoolean(null, true)
                        param.setResultValue(true)
                    }
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: enableSuperWallpaper failed", t)
            }
        }
        HookHelper.hookBefore(enableSuperWallpaper) { param -> overrideEnable(param) }
        HookHelper.hookBefore(initEnableMethod) { param -> overrideEnable(param) }
    }

    private fun countInstalledServices(context: Context): Int {
        val intent = Intent(SUPER_WALLPAPER_SERVICE_ACTION)
        val services = context.packageManager.queryIntentServices(
            intent,
            PackageManager.ResolveInfoFlags.of(0L),
        )
        return services.count { it.serviceInfo != null }
    }

    private companion object {
        const val SUPER_WALLPAPER_SERVICE_ACTION = "miui.service.wallpaper.SuperWallpaperService"
    }
}

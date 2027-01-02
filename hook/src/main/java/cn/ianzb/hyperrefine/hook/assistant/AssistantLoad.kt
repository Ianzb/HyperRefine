package cn.ianzb.hyperrefine.hook.assistant

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.wallpaper.WallpaperDimKeys

/**
 * 负一屏（`com.miui.personalassistant`）功能目标 Load。
 *
 * 分四处安装（各自独立开关）：
 * - `com.miui.personalassistant`：打开应用动画（同时为关闭缩回提供启动矩形与快照）、
 *   壁纸压暗模糊、出行助手卡片柔光玻璃；
 * - `system`（system_server）：圆角缩放过渡来源标记、返回缩回动画的应用关闭关联（需重启设备生效）；
 * - `com.android.systemui`（WindowManager Shell）：放行带标记的缩放过渡，避免被桌面远程过渡接管。
 */
class AssistantLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(
        AssistantKeys.TARGET_PACKAGE,
        AssistantKeys.TARGET_SYSTEM,
        AssistantKeys.TARGET_SYSTEMUI,
    )

    override fun onPackageLoaded(target: PackageTarget) {
        when {
            target.isSystemServer -> {
                val openAnimation = HookPrefs.getBoolean(AssistantKeys.OPEN_ANIM, false)
                val returnAnimation = HookPrefs.getBoolean(AssistantKeys.RETURN_FLIGHT, false)
                initHook(AssistantScaleMarkHook(), openAnimation)
                initHook(AssistantCloseScaleHook(), openAnimation && returnAnimation)
            }

            target.packageName == AssistantKeys.TARGET_PACKAGE -> {
                initHook(
                    AssistantWallpaperDimBlurHook(),
                    HookPrefs.getBoolean(WallpaperDimKeys.ENABLED, false),
                )
                initHook(
                    AssistantOpenAnimHook(),
                    HookPrefs.getBoolean(AssistantKeys.OPEN_ANIM, false),
                )
                initHook(
                    AssistantTravelGlassHook(),
                    HookPrefs.getBoolean(AssistantKeys.TRAVEL_GLASS, false),
                )
            }

            target.packageName == AssistantKeys.TARGET_SYSTEMUI -> {
                initHook(
                    AssistantShellScaleHook(),
                    HookPrefs.getBoolean(AssistantKeys.OPEN_ANIM, false),
                )
            }
        }
    }
}

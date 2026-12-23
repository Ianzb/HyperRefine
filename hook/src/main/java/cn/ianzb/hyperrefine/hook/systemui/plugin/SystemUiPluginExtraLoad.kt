package cn.ianzb.hyperrefine.hook.systemui.plugin

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.systemui.controlcenter.ControlCenterExtraKeys

/**
 * SystemUI 插件桥侧功能入口（作用域仅需 `com.android.systemui`）：
 * 隐藏编辑按钮、点击亮度图标切自动亮度、晕车缓解磁贴能力判定解锁。
 * 这三项均经 `SystemUiPluginBridge` 异步挂载且回调实时读取开关，UI `showStatus=false`。
 */
class SystemUiPluginExtraLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(ControlCenterExtraKeys.TARGET)

    override fun onPackageLoaded(target: PackageTarget) {
        initHook(HideEditButtonHook(), true)
        initHook(BrightnessIconAutoToggleHook(), true)
        initHook(CarSicknessTileHook(), true)
    }
}

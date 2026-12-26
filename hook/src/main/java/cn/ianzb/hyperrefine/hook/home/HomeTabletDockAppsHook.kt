package cn.ianzb.hyperrefine.hook.home

import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.hook.nativehook.BaseNativeHook

/**
 * 平板桌面底栏：解锁固定应用数量上限（最多 9 个）。
 *
 * 原生补丁仅作用于平板分支的上限计算与超额迁移阈值，手机与旧控制器路径保持官方行为。
 */
class HomeTabletDockAppsHook : BaseNativeHook() {

    override val libraryName: String = "nativehook"

    override val key: String = HomeKeys.TABLET_DOCK_UNLOCK_APPS

    override val required: Boolean = false

    override val description: String = "平板底栏固定应用最多 9 个"

    override val deviceScope: Set<DeviceType> = setOf(DeviceType.PAD)
}

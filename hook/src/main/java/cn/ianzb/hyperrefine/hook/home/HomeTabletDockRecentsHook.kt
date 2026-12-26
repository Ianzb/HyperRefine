package cn.ianzb.hyperrefine.hook.home

import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.hook.nativehook.BaseNativeHook

/**
 * 平板桌面底栏：解锁最近任务应用数量上限（最多 5 个）。
 *
 * 原生补丁仅作用于平板分支的推荐数量上限计算，保留官方排序、去重与图标更新。
 */
class HomeTabletDockRecentsHook : BaseNativeHook() {

    override val libraryName: String = "nativehook"

    override val key: String = HomeKeys.TABLET_DOCK_UNLOCK_RECENTS

    override val required: Boolean = false

    override val description: String = "平板底栏最近任务最多 5 个"

    override val deviceScope: Set<DeviceType> = setOf(DeviceType.PAD)
}

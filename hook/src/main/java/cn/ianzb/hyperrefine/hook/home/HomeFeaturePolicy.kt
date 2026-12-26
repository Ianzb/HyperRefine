package cn.ianzb.hyperrefine.hook.home

import cn.ianzb.hyperrefine.hook.device.DeviceType

/** 桌面增强功能的设备准入与容量常量。 */
object HomeFeaturePolicy {

    const val TABLET_DOCK_FIXED_LIMIT = 9
    const val TABLET_DOCK_RECENT_LIMIT = 5

    private val tabletOnlyKeys = setOf(
        HomeKeys.TABLET_DOCK_UNLOCK_APPS,
        HomeKeys.TABLET_DOCK_UNLOCK_RECENTS,
    )

    fun isTabletOnly(key: String): Boolean = key in tabletOnlyKeys

    fun isAllowedOnDevice(key: String, device: DeviceType): Boolean =
        !isTabletOnly(key) || device == DeviceType.PAD

    fun isEffectiveEnabled(key: String, prefEnabled: Boolean, device: DeviceType): Boolean =
        prefEnabled && isAllowedOnDevice(key, device)
}

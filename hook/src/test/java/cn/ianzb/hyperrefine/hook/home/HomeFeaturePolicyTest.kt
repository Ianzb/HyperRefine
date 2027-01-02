package cn.ianzb.hyperrefine.hook.home

import cn.ianzb.hyperrefine.hook.device.DeviceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeFeaturePolicyTest {

    @Test
    fun tabletDockFeaturesAreOnlyAllowedOnPad() {
        val tabletKeys = listOf(
            HomeKeys.TABLET_DOCK_UNLOCK_APPS,
            HomeKeys.TABLET_DOCK_UNLOCK_RECENTS,
        )
        for (key in tabletKeys) {
            assertTrue(HomeFeaturePolicy.isTabletOnly(key))
            assertTrue(HomeFeaturePolicy.isAllowedOnDevice(key, DeviceType.PAD))
            assertFalse(HomeFeaturePolicy.isAllowedOnDevice(key, DeviceType.PHONE))
            assertFalse(HomeFeaturePolicy.isAllowedOnDevice(key, DeviceType.FOLD))
            assertTrue(HomeFeaturePolicy.isEffectiveEnabled(key, true, DeviceType.PAD))
            assertFalse(HomeFeaturePolicy.isEffectiveEnabled(key, true, DeviceType.PHONE))
            assertFalse(HomeFeaturePolicy.isEffectiveEnabled(key, true, DeviceType.FOLD))
            assertFalse(HomeFeaturePolicy.isEffectiveEnabled(key, false, DeviceType.PAD))
        }
    }

    @Test
    fun phoneAndTabletFeaturesRemainAvailableOnAllDevices() {
        val commonKeys = listOf(
            HomeKeys.HIDE_RECENTS_WORLD_CIRCULATE,
            HomeKeys.SHOW_DRAWER_TITLES_IN_NO_WORD,
            HomeKeys.HIDE_REPORT_TEXT,
            HomeKeys.LONG_PRESS_SHARE_APP,
            HomeKeys.SHORTCUT_MENU_SOFT_GLASS,
            HomeKeys.SHORTCUT_HIDE_APP_DETAILS,
            HomeKeys.SHORTCUT_HIDE_UNINSTALL,
            HomeKeys.SHORTCUT_HIDE_SMALL_WINDOW,
            HomeKeys.SHORTCUT_HIDE_SPLIT_SCREEN,
            HomeKeys.SHORTCUT_HIDE_ICON_SIZE,
            HomeKeys.SHORTCUT_HIDE_EDIT,
            HomeKeys.SHORTCUT_HIDE_DELETE,
        )
        for (key in commonKeys) {
            assertFalse(HomeFeaturePolicy.isTabletOnly(key))
            for (device in DeviceType.values()) {
                assertTrue(HomeFeaturePolicy.isAllowedOnDevice(key, device))
                assertTrue(HomeFeaturePolicy.isEffectiveEnabled(key, true, device))
                assertFalse(HomeFeaturePolicy.isEffectiveEnabled(key, false, device))
            }
        }
    }

    @Test
    fun hookDeclarationsCarryDistinctKeysAndExpectedDeviceScope() {
        val shortcutHooks = listOf(
            HomeShortcutHideHook(HomeKeys.SHORTCUT_HIDE_APP_DETAILS, "快捷菜单隐藏应用信息入口"),
            HomeShortcutHideHook(HomeKeys.SHORTCUT_HIDE_UNINSTALL, "快捷菜单隐藏卸载入口"),
            HomeShortcutHideHook(HomeKeys.SHORTCUT_HIDE_SMALL_WINDOW, "快捷菜单隐藏小窗入口"),
            HomeShortcutHideHook(HomeKeys.SHORTCUT_HIDE_SPLIT_SCREEN, "快捷菜单隐藏分屏入口"),
            HomeShortcutHideHook(HomeKeys.SHORTCUT_HIDE_ICON_SIZE, "快捷菜单隐藏图标大小入口"),
            HomeShortcutHideHook(HomeKeys.SHORTCUT_HIDE_EDIT, "快捷菜单隐藏编辑入口"),
            HomeShortcutHideHook(HomeKeys.SHORTCUT_HIDE_DELETE, "快捷菜单隐藏删除入口"),
        )
        val hooks = listOf(
            HomeShareAppHook(),
            HomeShortcutMenuSoftGlassHook(),
            HomeTabletDockAppsHook(),
            HomeTabletDockRecentsHook(),
        ) + shortcutHooks
        assertEquals(hooks.map { it.key }.toSet().size, hooks.size)
        assertEquals(
            listOf(
                HomeKeys.LONG_PRESS_SHARE_APP,
                HomeKeys.SHORTCUT_MENU_SOFT_GLASS,
                HomeKeys.TABLET_DOCK_UNLOCK_APPS,
                HomeKeys.TABLET_DOCK_UNLOCK_RECENTS,
                HomeKeys.SHORTCUT_HIDE_APP_DETAILS,
                HomeKeys.SHORTCUT_HIDE_UNINSTALL,
                HomeKeys.SHORTCUT_HIDE_SMALL_WINDOW,
                HomeKeys.SHORTCUT_HIDE_SPLIT_SCREEN,
                HomeKeys.SHORTCUT_HIDE_ICON_SIZE,
                HomeKeys.SHORTCUT_HIDE_EDIT,
                HomeKeys.SHORTCUT_HIDE_DELETE,
            ),
            hooks.map { it.key },
        )
        assertEquals(7, shortcutHooks.map { it.key }.toSet().size)
        hooks.forEach {
            assertEquals("nativehook", it.libraryName)
            assertFalse(it.required)
            assertTrue(it.description.isNotBlank())
        }
        assertNull(hooks[0].deviceScope)
        assertNull(hooks[1].deviceScope)
        assertEquals(setOf(DeviceType.PAD), hooks[2].deviceScope)
        assertEquals(setOf(DeviceType.PAD), hooks[3].deviceScope)
        for (index in 4 until hooks.size) {
            assertNull(hooks[index].deviceScope)
        }
        assertEquals(9, HomeFeaturePolicy.TABLET_DOCK_FIXED_LIMIT)
        assertEquals(5, HomeFeaturePolicy.TABLET_DOCK_RECENT_LIMIT)
    }
}

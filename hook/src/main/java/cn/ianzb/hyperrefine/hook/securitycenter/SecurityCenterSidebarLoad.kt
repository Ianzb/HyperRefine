package cn.ianzb.hyperrefine.hook.securitycenter

import cn.ianzb.hyperrefine.hook.base.BaseLoad
import cn.ianzb.hyperrefine.hook.base.PackageTarget
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.securitycenter.sidebar.SidebarAppearanceHook
import cn.ianzb.hyperrefine.hook.securitycenter.sidebar.SidebarIconCountHook
import cn.ianzb.hyperrefine.hook.securitycenter.sidebar.SidebarKeys
import cn.ianzb.hyperrefine.hook.securitycenter.sidebar.SidebarRecentCountHook
import cn.ianzb.hyperrefine.hook.securitycenter.sidebar.SidebarShapeHook
import cn.ianzb.hyperrefine.hook.securitycenter.sidebar.SIDEBAR_RECENT_COUNT_DEFAULT
import cn.ianzb.hyperrefine.hook.securitycenter.sidebar.readSidebarRecentCount

/**
 * 手机管家侧边栏扩展 Load：双列布局/缩放/间距、图标数量与最近常用应用数量、卡片圆角与胶囊按钮。
 * 各 Hook 独立安装，关闭或锚点失效时保持系统原生侧边栏。
 */
class SecurityCenterSidebarLoad : BaseLoad() {

    override val targetPackages: List<String> = listOf(SidebarKeys.TARGET)

    override fun onPackageLoaded(target: PackageTarget) {
        val dualRow = HookPrefs.getBoolean(SidebarKeys.DUAL_ROW, false)
        val columnSpacingEnabled = dualRow &&
            HookPrefs.getBoolean(SidebarKeys.COLUMN_SPACING_ENABLED, false)
        val heightScaleEnabled = HookPrefs.getBoolean(SidebarKeys.HEIGHT_SCALE_ENABLED, false)
        val widthScaleEnabled = HookPrefs.getBoolean(SidebarKeys.WIDTH_SCALE_ENABLED, false)
        val iconScaleEnabled = HookPrefs.getBoolean(SidebarKeys.ICON_SCALE_ENABLED, false)
        val appearanceKeys = buildList {
            if (dualRow) add(SidebarKeys.DUAL_ROW)
            if (columnSpacingEnabled) add(SidebarKeys.COLUMN_SPACING_ENABLED)
            if (heightScaleEnabled) add(SidebarKeys.HEIGHT_SCALE_ENABLED)
            if (widthScaleEnabled) add(SidebarKeys.WIDTH_SCALE_ENABLED)
            if (iconScaleEnabled) add(SidebarKeys.ICON_SCALE_ENABLED)
        }
        if (appearanceKeys.isNotEmpty()) {
            initHook(SidebarAppearanceHook(appearanceKeys), true)
        }

        val countMode = HookPrefs.getString(SidebarKeys.ICON_COUNT_MODE, "0") ?: "0"
        if (countMode in SidebarKeys.COUNT_MODE_VALUES && countMode != "0") {
            initHook(SidebarIconCountHook(), true)
        }

        if (readSidebarRecentCount() != SIDEBAR_RECENT_COUNT_DEFAULT) {
            initHook(SidebarRecentCountHook(), true)
        }

        val radiusEnabled = HookPrefs.getBoolean(SidebarKeys.CARD_RADIUS_ENABLED, false)
        val capsuleButton = HookPrefs.getBoolean(SidebarKeys.CAPSULE_BUTTON, false)
        val advancedMaterial = capsuleButton &&
            HookPrefs.getBoolean(SidebarKeys.CAPSULE_ADVANCED_MATERIAL, false)
        val shapeKeys = buildList {
            if (radiusEnabled) add(SidebarKeys.CARD_RADIUS_ENABLED)
            if (capsuleButton) add(SidebarKeys.CAPSULE_BUTTON)
            if (advancedMaterial) add(SidebarKeys.CAPSULE_ADVANCED_MATERIAL)
        }
        if (shapeKeys.isNotEmpty()) {
            initHook(SidebarShapeHook(shapeKeys), true)
        }
    }
}

package cn.ianzb.hyperrefine.hook.systemui.statusbar

/**
 * 状态栏空白区域双击旧开关（`statusbar_double_tap_sleep`）向通用动作迁移的纯决策逻辑。
 */
object StatusBarTapActionMigration {

    /**
     * 迁移计划：写入的新双击动作（null 表示不写入）与是否删除旧键。
     *
     * - 旧键不存在：不改写任何配置；
     * - 旧键存在且开启、且尚未设置新双击动作：写入锁屏动作并删除旧键；
     * - 旧键存在但已关闭或已设置新双击动作：保留新动作，仅删除旧键。
     */
    data class Plan(val doubleTapAction: String?, val removeLegacy: Boolean)

    fun plan(hasLegacy: Boolean, legacyEnabled: Boolean, hasDoubleTapAction: Boolean): Plan = when {
        !hasLegacy -> Plan(null, false)
        legacyEnabled && !hasDoubleTapAction -> Plan(StatusBarExtraKeys.ACTION_LOCK_SCREEN, true)
        else -> Plan(null, true)
    }
}

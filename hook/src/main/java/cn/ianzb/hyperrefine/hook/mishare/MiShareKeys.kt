package cn.ianzb.hyperrefine.hook.mishare

/**
 * 小米互传相关功能配置键。
 *
 * Hook 侧 [cn.ianzb.hyperrefine.hook.base.BaseHook.key] 与 App 侧 `OptionSpec.key` 共用本常量。
 */
object MiShareKeys {

    const val TARGET_PACKAGE = "com.miui.mishare.connectivity"

    /** 禁用互传自动关闭。 */
    const val NO_AUTO_TURN_OFF = "b3_mishare_no_auto_turn_off"
}

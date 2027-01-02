package cn.ianzb.hyperrefine.hook.assistant

/**
 * 负一屏（智能助理，`com.miui.personalassistant`）功能的配置键。
 *
 * Hook 侧 [cn.ianzb.hyperrefine.hook.base.BaseHook.key] 与 App 侧 `OptionSpec.key` 共用本常量。
 */
object AssistantKeys {

    /** 负一屏宿主应用 / 进程。 */
    const val TARGET_PACKAGE = "com.miui.personalassistant"

    /** system_server 伪包名（见 `PackageTarget`）。 */
    const val TARGET_SYSTEM = "system"

    /** 系统界面（Shell 过渡过滤所在进程）。 */
    const val TARGET_SYSTEMUI = "com.android.systemui"

    /** 打开应用动画：从负一屏各组件位置按系统圆角缩放动画放大展开。 */
    const val OPEN_ANIM = "assistant_open_anim"

    /** 返回缩回动画：关闭应用回到负一屏时缩回原组件位置（需 system_server 侧放行）。 */
    const val RETURN_FLIGHT = "assistant_return_flight"

    /** 负一屏出行助手卡片柔光玻璃。 */
    const val TRAVEL_GLASS = "assistant_travel_glass"
}

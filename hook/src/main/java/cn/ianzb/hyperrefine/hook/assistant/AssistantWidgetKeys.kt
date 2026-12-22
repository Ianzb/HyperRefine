package cn.ianzb.hyperrefine.hook.assistant

/**
 * 负一屏（`com.miui.personalassistant`）扩展功能的配置键。
 *
 * Hook 侧 [cn.ianzb.hyperrefine.hook.base.BaseHook.key] 与 App 侧 `OptionSpec.key` 共用本常量。
 */
object AssistantWidgetKeys {

    /** 负一屏宿主应用。 */
    const val TARGET_PACKAGE = "com.miui.personalassistant"

    /** 解除小部件数量限制：放行总数上限判定，允许继续添加小部件。 */
    const val UNLOCK_WIDGET_LIMIT = "b3_personalassistant_unlock_widget_limit"
}

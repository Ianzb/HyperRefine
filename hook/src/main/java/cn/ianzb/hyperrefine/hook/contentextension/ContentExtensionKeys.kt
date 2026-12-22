package cn.ianzb.hyperrefine.hook.contentextension

/**
 * 内容扩展相关功能配置键。
 *
 * Hook 侧 [cn.ianzb.hyperrefine.hook.base.BaseHook.key] 与 App 侧 `OptionSpec.key` 共用本常量。
 */
object ContentExtensionKeys {

    const val TARGET_PACKAGE = "com.miui.contentextension"

    /** 开放双指长按。 */
    const val DOUBLE_PRESS = "b3_contentextension_double_press"
}

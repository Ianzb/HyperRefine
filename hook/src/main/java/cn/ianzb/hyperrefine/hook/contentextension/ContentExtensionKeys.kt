package cn.ianzb.hyperrefine.hook.contentextension

/** 内容扩展相关功能配置键。 */
object ContentExtensionKeys {

    const val TARGET_PACKAGE = "com.miui.contentextension"

    /** 开放双指长按。 */
    const val DOUBLE_PRESS = "b3_contentextension_double_press"

    /** 传送门链接使用小窗打开（依赖 system 侧跳转小窗总开关）。 */
    const val PORTAL_FREEFORM_JUMP = "freeform_jump_portal"

    /** 传送门搜索改用浏览器。 */
    const val BROWSER_SEARCH = "b3_contentextension_browser_search"

    /** 传送门搜索使用的搜索引擎。 */
    const val BROWSER_SEARCH_ENGINE = "b3_contentextension_browser_search_engine"

    /** 传送门自定义搜索地址。 */
    const val BROWSER_SEARCH_CUSTOM_URL = "b3_contentextension_browser_search_custom_url"

    /** 超级小爱集成：识屏卡片与背屏贴图入口。 */
    const val XIAOAI_INTEGRATION = "b3_contentextension_xiaoai_integration"
}

package cn.ianzb.hyperrefine.hook.home

import cn.ianzb.hyperrefine.hook.nativehook.BaseNativeHook

/**
 * 桌面卸载对话框：隐藏部分应用卸载对话框中的「举报该应用」入口。
 *
 * 由原生库对 Dart AOT 函数 `UninstallController._shouldShowReport` 打补丁，
 * 使该入口恒返回 false，对话框中的其他按钮与卸载流程保持原样。作用域为 `com.miui.home`。
 */
class HomeHideReportTextHook : BaseNativeHook() {

    override val libraryName: String = "nativehook"

    override val key: String = HomeKeys.HIDE_REPORT_TEXT

    override val required: Boolean = false

    override val description: String = "隐藏应用卸载对话框中的举报入口"
}

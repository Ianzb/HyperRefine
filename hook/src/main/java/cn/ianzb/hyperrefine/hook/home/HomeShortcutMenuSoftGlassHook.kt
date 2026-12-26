package cn.ianzb.hyperrefine.hook.home

import cn.ianzb.hyperrefine.hook.nativehook.BaseNativeHook

/**
 * 桌面长按快捷菜单：使用官方 HyperMaterial 柔光玻璃背景判定。
 *
 * 原生补丁放行 `ShortcutMenu.build` 的材质禁用谓词，并将
 * `LayerMaterialState.hasBackdropMaterial` 背景材质闸门与
 * `_PopupMenuFolmeAnimationState._isMaterialEffective` 超材质判定放行到官方
 * HyperMaterial 管线；原生库同时在 `libhyper_os_flutter.so` 的
 * `DrawHyperMaterial` / `FindGlassFilter` 入口接管玻璃注入。
 * 作用域为 `com.miui.home`。
 */
class HomeShortcutMenuSoftGlassHook : BaseNativeHook() {

    override val libraryName: String = "nativehook"

    override val key: String = HomeKeys.SHORTCUT_MENU_SOFT_GLASS

    override val required: Boolean = false

    override val description: String = "快捷菜单背景使用官方柔光玻璃材质"
}

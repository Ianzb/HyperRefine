package cn.ianzb.hyperrefine.hook.sogou

import cn.ianzb.hyperrefine.hook.prefs.HookPrefs

object FullImeListKeys {
    const val MASTER = "ime_full_list_master"
    const val SYSTEM_SIDE = "ime_full_list_system"
    const val IME_SIDE_LIST = "ime_full_list_ime_side"
    const val IME_HEIGHT_UNLOCK = "ime_list_height_unlock"

    const val TARGET_SYSTEM = "system"
    const val TARGET_IME = "com.sohu.inputmethod.sogou.xiaomi"

    fun isSystemEnabled(): Boolean =
        HookPrefs.getBoolean(MASTER, false) && HookPrefs.getBoolean(SYSTEM_SIDE, false)

    fun isImeListEnabled(): Boolean =
        HookPrefs.getBoolean(MASTER, false) && HookPrefs.getBoolean(IME_SIDE_LIST, false)
}

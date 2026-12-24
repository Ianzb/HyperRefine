package cn.ianzb.hyperrefine.hook.systemui.statusbar

internal object StatusBarIconVisibilityPolicy {

    fun surfaceHide(display: String, centerHost: Boolean): Boolean? = when (display) {
        StatusBarIconMode.CC_ONLY_SHOW.value -> !centerHost
        StatusBarIconMode.CC_ONLY_HIDE.value -> centerHost
        else -> null
    }

    /**
     * MiuiStatusIconContainer 只跳过 ignoredSlots 中的 slot，View.GONE 仍占位；
     * 隐藏模式与仅控制中心模式都要落到每个图标组自己的 ignoredSlots。
     */
    fun ignoredHide(synthetic: Boolean, surfaceHide: Boolean?, hide: Boolean): Boolean = when {
        synthetic -> (surfaceHide ?: false) || hide
        surfaceHide != null -> surfaceHide
        else -> hide
    }

    /**
     * 只认领容器原本没有的 slot，释放时也只撤销模块自己添加的项，
     * 不改动 RIGHT_BLOCK_LIST / CONTROL_CENTER_BLOCK_LIST 等原生忽略。
     */
    fun applyIgnoredSlot(
        currentIgnored: MutableList<String>,
        moduleIgnored: MutableSet<String>,
        slot: String,
        ignore: Boolean,
    ): Boolean {
        if (ignore) {
            if (slot in currentIgnored) return false
            currentIgnored += slot
            moduleIgnored += slot
            return true
        }
        if (!moduleIgnored.remove(slot)) return false
        return currentIgnored.remove(slot)
    }
}

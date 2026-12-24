package cn.ianzb.hyperrefine.ui.component.statusbar

import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry

internal fun loadStatusBarOrder(saved: String, movableIds: List<String>): List<String> {
    val available = movableIds.toSet()
    val parsed = saved.split(',').map(String::trim).filter { it in available }.distinct()
    if (parsed.isEmpty()) return movableIds.distinct()
    val result = parsed.toMutableList()
    val mobileType = StatusBarIconRegistry.MOBILE_TYPE
    if (mobileType in available && mobileType !in result) {
        // 旧保存顺序没有独立类型项时紧跟移动网络，而不是被追加到末尾。
        val mobileIndex = result.indexOf(StatusBarIconRegistry.MOBILE)
        if (mobileIndex >= 0) result.add(mobileIndex + 1, mobileType)
    }
    result += movableIds.filter { it !in result }
    return result
}

internal fun moveStatusBarOrder(order: List<String>, id: String, delta: Int): List<String> {
    val current = order.indexOf(id)
    if (current < 0) return order
    val target = (current + delta).coerceIn(0, order.lastIndex)
    if (target == current) return order
    return order.toMutableList().apply {
        removeAt(current)
        add(target, id)
    }
}

internal fun encodeStatusBarOrder(order: List<String>, defaultOrder: List<String>): String =
    if (order == defaultOrder) "" else order.joinToString(",")

package cn.ianzb.hyperrefine.ui.component.statusbar

internal fun loadStatusBarOrder(saved: String, movableIds: List<String>): List<String> {
    val available = movableIds.toSet()
    val parsed = saved.split(',').map(String::trim).filter { it in available }
    return (parsed + movableIds.filter { it !in parsed }).distinct()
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

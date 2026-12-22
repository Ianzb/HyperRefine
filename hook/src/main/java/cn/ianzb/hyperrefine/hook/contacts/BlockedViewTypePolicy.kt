package cn.ianzb.hyperrefine.hook.contacts

object BlockedViewTypePolicy {
    private val blockedViewTypes = setOf(2, 3, 4, 6, 7)

    fun isBlocked(value: Any?): Boolean = value is Int && value in blockedViewTypes

    fun filterBlocked(list: MutableList<*>): Int {
        val iterator = list.iterator()
        while (iterator.hasNext()) {
            if (isBlocked(iterator.next())) iterator.remove()
        }
        return list.size
    }
}

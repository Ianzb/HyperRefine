package cn.ianzb.hyperrefine.hook.systemui.radius

/**
 * 可嵌套、可异常恢复的音量圆角上下文栈。
 *
 * 每次 [push] 保存进入前的 [cc] / [expanded]，[pop] 精确恢复；[withContext] 保证原方法抛出异常时
 * 仍恢复上下文，避免后续圆角判断串场。
 */
internal class VolumeContextStack {
    var cc: Boolean? = null
        private set
    var expanded: Boolean? = null
        private set

    private var stack = IntArray(8)
    private var depth = 0

    fun push(cc: Boolean?, expanded: Boolean?) {
        if (depth == stack.size) stack = stack.copyOf(depth * 2)
        stack[depth++] = (encode(this.cc) shl 2) or encode(this.expanded)
        if (cc != null) this.cc = cc
        if (expanded != null) this.expanded = expanded
    }

    fun pop() {
        if (depth == 0) return
        val saved = stack[--depth]
        cc = decode((saved ushr 2) and 3)
        expanded = decode(saved and 3)
    }

    fun <T> withContext(cc: Boolean?, expanded: Boolean? = null, block: () -> T): T {
        push(cc, expanded)
        return try {
            block()
        } finally {
            pop()
        }
    }

    private fun encode(v: Boolean?): Int = when (v) {
        null -> 0
        false -> 1
        true -> 2
    }

    private fun decode(v: Int): Boolean? = when (v) {
        1 -> false
        2 -> true
        else -> null
    }
}

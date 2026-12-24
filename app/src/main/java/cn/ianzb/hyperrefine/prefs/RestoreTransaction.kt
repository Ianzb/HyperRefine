package cn.ianzb.hyperrefine.prefs

/** In-process compensation. Register undo before applying a step that can partially succeed. */
internal class RestoreTransaction {
    private val undo = ArrayDeque<() -> Unit>()

    fun step(rollback: () -> Unit, apply: () -> Unit) {
        undo.addFirst(rollback)
        apply()
    }

    fun execute(block: RestoreTransaction.() -> Unit) {
        try {
            block()
        } catch (failure: Exception) {
            for (rollback in undo) {
                try {
                    rollback()
                } catch (secondary: Exception) {
                    if (secondary !== failure) failure.addSuppressed(secondary)
                }
            }
            throw failure
        } finally {
            undo.clear()
        }
    }
}

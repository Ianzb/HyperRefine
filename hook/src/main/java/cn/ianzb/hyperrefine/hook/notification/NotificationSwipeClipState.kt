package cn.ianzb.hyperrefine.hook.notification

import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.abs

internal object NotificationSwipeClipPolicy {
    private const val ACTIVE_TRANSLATION = 0.5f

    fun isActiveTranslation(translation: Float): Boolean = abs(translation) >= ACTIVE_TRANSLATION

    /** 仍挂载或作为 transient view 临时挂回时继续关闭裁剪，直到真正离开窗口。 */
    fun keepsClipDisabled(attachedToWindow: Boolean, hasTransientContainer: Boolean): Boolean =
        attachedToWindow || hasTransientContainer
}

internal class NotificationSwipeClipState<K : Any> {
    private val parentByChild = WeakHashMap<K, K>()
    private val targetsByChild = WeakHashMap<K, MutableSet<K>>()

    fun isTracked(child: K): Boolean =
        parentByChild.containsKey(child) || targetsByChild.containsKey(child)

    fun parentOf(child: K): K? = parentByChild[child]

    fun activate(child: K, parent: K): MutableSet<K> {
        parentByChild[child] = parent
        return targetsByChild.getOrPut(child) {
            Collections.newSetFromMap(WeakHashMap<K, Boolean>())
        }
    }

    fun deactivate(child: K): Boolean {
        val hadParent = parentByChild.remove(child) != null
        val hadTargets = targetsByChild.remove(child) != null
        return hadParent || hadTargets
    }

    fun activeTargets(): Set<K> {
        val used = HashSet<K>()
        targetsByChild.values.forEach { used.addAll(it) }
        return used
    }
}

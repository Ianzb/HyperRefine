package cn.ianzb.hyperrefine.hook.connect.mirror

import android.view.SurfaceView
import java.lang.ref.WeakReference
import java.util.Collections
import java.util.WeakHashMap

/**
 * 浮窗状态登记表（弱引用），供各 hook 回调在实例间共享。
 */
internal object MirrorFloatStore {

    // FloatState 由窗口自己的布局/触摸监听持有，并反向引用 root、sink 和控制器。
    // 只弱引用键仍会通过 value 把整个窗口留在进程中。
    class StateIndex {
        private val states = WeakHashMap<Any, WeakReference<FloatState>>()

        @Synchronized operator fun get(owner: Any?): FloatState? = states[owner]?.get()

        @Synchronized operator fun set(owner: Any, state: FloatState) {
            states[owner] = WeakReference(state)
        }
    }

    val floatingStates = StateIndex()
    val rootStates = StateIndex()
    val bubbleControllerStates = StateIndex()

    val bubbleControllerHooked: MutableSet<Class<*>> =
        Collections.newSetFromMap(WeakHashMap())

    val surfaceRateCallbacks: MutableSet<SurfaceView> =
        Collections.newSetFromMap(WeakHashMap())

    @Volatile
    private var active = WeakReference<FloatState>(null)
    var activeFloatingState: FloatState?
        get() = active.get()
        set(value) { active = WeakReference(value) }

    /** 折叠 / 恢复动画进行中的状态（原生气泡回调期间使用）。 */
    fun pendingCollapseState(): FloatState? =
        activeFloatingState?.takeIf { it.pendingCollapse }

    fun stateForBubbleController(obj: Any?): FloatState? {
        val state = activeFloatingState ?: return null
        val controller = state.bubbleController ?: return null
        return if (obj != null && controller.javaClass == obj.javaClass) state else null
    }
}

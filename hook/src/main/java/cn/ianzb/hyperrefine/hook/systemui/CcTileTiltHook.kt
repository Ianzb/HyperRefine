package cn.ianzb.hyperrefine.hook.systemui

import android.view.MotionEvent
import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.HookParam
import java.lang.ref.WeakReference
import java.lang.reflect.Array as JArray
import java.lang.reflect.Method
import java.util.WeakHashMap
import kotlin.math.abs

/**
 * 为控制中心小磁贴增加与原生大磁贴一致的按压倾斜（±5°、四象限支点、原生 Folme 缓动）。
 *
 * 只作用于 `QSItemViewHolder`（普通小磁贴与组合卡片的子磁贴）；大磁贴 / 播放器卡片本身
 * 由 `RotationItemViewHolder` 提供倾斜，不在这里重复处理。
 */
class CcTileTiltHook : BaseHook() {

    override val key = KEY

    override fun init() {
        val loader = target.classLoader ?: return
        PluginLoader.register(key, loader, ::install)
    }

    private fun install(loader: ClassLoader) {
        runCatching {
            val scale = loader.loadClass("miui.systemui.controlcenter.panel.main.recyclerview.ScaleItemViewHolder")
            val qs = loader.loadClass("miui.systemui.controlcenter.panel.main.qs.QSItemViewHolder")
            val rotation = loader.loadClass("miui.systemui.controlcenter.panel.main.recyclerview.RotationItemViewHolder")
            val floatProperty = loader.loadClass("miuix.animation.property.FloatProperty")
            val viewProperty = loader.loadClass("miuix.animation.property.ViewProperty")
            val folme = loader.loadClass("miuix.animation.Folme")
            val stateClass = loader.loadClass("miuix.animation.IStateStyle")
            val targetClass = loader.loadClass("miuix.animation.IAnimTarget")
            val easeClass = loader.loadClass("miuix.animation.utils.EaseManager\$EaseStyle")

            val propArrayClass = JArray.newInstance(floatProperty, 0).javaClass
            val objectArrayClass = arrayOfNulls<Any>(0).javaClass

            fun staticEase(name: String): Any {
                val field = rotation.getDeclaredField(name)
                field.isAccessible = true
                return field.get(null)!!
            }

            val downEase = staticEase("EASE_ROTATION_DOWN")
            val cancelEase = staticEase("EASE_ROTATION_CANCEL")
            val triggerEase = staticEase("EASE_ROTATION_TRIGGER")
            val rotX = viewProperty.getField("ROTATION_X").get(null)!!
            val rotY = viewProperty.getField("ROTATION_Y").get(null)!!

            val useValue = folme.getMethod("useValue", objectArrayClass)
            val setEase = stateClass.getMethod("setEase", easeClass, propArrayClass)
            val to = stateClass.getMethod("to", objectArrayClass)
            val setTo = stateClass.getMethod("setTo", objectArrayClass)
            val getTarget = stateClass.getMethod("getTarget")
            val isAnimRunning = targetClass.getMethod("isAnimRunning", propArrayClass)
            val frame = scale.getMethod("getChangeFrame")
            val ignoreField = scale.getDeclaredField("ignoreRelease").apply { isAccessible = true }

            val touchDown = scale.getDeclaredMethod("touchDown", MotionEvent::class.java)
            val touchRelease = scale.getDeclaredMethod("touchRelease")
            val touchReleaseNow = scale.getDeclaredMethod("touchReleaseNow")
            val touchTrigger = scale.getDeclaredMethod("touchTrigger")
            val onStartDrag = scale.getDeclaredMethod("onStartDrag")
            val onAttached = scale.getDeclaredMethod("onViewAttachedToWindow")
            val recycle = qs.getDeclaredMethod("recycle")

            val watches = WeakHashMap<View, WatchState>()

            fun propsArray(vararg items: Any): Any =
                JArray.newInstance(floatProperty, items.size).also { array ->
                    items.forEachIndexed { index, item -> JArray.set(array, index, item) }
                }

            fun stateOf(view: View): Any? = runCatching {
                useValue.invoke(null, *arrayOf<Any?>(arrayOf<Any?>(view)))
            }.getOrNull()

            fun animate(state: Any, ease: Any, targetX: Float, targetY: Float) {
                setEase.invoke(state, ease, propsArray(rotX, rotY))
                to.invoke(state, *arrayOf<Any?>(arrayOf<Any?>(rotX, targetX, rotY, targetY)))
            }

            fun resetNow(view: View, state: Any?) {
                if (state != null) {
                    runCatching {
                        setTo.invoke(state, *arrayOf<Any?>(arrayOf<Any?>(rotX, 0f, rotY, 0f)))
                    }
                }
                runCatching {
                    view.rotationX = 0f
                    view.rotationY = 0f
                    view.resetPivot()
                }
            }

            fun isRunning(state: Any): Boolean = runCatching {
                val target = getTarget.invoke(state) ?: return@runCatching false
                isAnimRunning.invoke(target, *arrayOf<Any?>(propsArray(rotX, rotY))) as? Boolean ?: false
            }.getOrDefault(false)

            fun watchReset(view: View, state: Any) {
                val watch = watches.getOrPut(view) { WatchState() }
                watch.pendingReset = true
                if (watch.posted) return
                watch.posted = true
                val reference = WeakReference(view)
                val runnable = object : Runnable {
                    override fun run() {
                        val target = reference.get() ?: return
                        val owned = watches[target] ?: return
                        owned.posted = false
                        if (!target.isAttachedToWindow) {
                            runCatching { target.resetPivot() }
                            return
                        }
                        val settled = !isRunning(state) &&
                            (!owned.pendingReset || (abs(target.rotationX) < 0.01f && abs(target.rotationY) < 0.01f))
                        if (settled) {
                            if (owned.pendingReset) {
                                resetNow(target, state)
                                owned.pendingReset = false
                            }
                            owned.frames = 0
                            return
                        }
                        if (++owned.frames > MAX_WATCH_FRAMES) {
                            if (owned.pendingReset) resetNow(target, state)
                            owned.pendingReset = false
                            owned.frames = 0
                            return
                        }
                        owned.posted = true
                        target.postOnAnimation(this)
                    }
                }
                view.postOnAnimation(runnable)
            }

            fun holderView(holder: Any?): View? =
                runCatching { frame.invoke(holder) as? View }.getOrNull()

            fun easeToZero(holder: Any?, ease: Any, immediate: Boolean) {
                if (!qs.isInstance(holder) || !HookPrefs.getBoolean(key, false)) return
                val view = holderView(holder) ?: return
                val state = stateOf(view) ?: return
                if (immediate) {
                    resetNow(view, state)
                } else {
                    runCatching {
                        setEase.invoke(state, ease, propsArray(rotX, rotY))
                        to.invoke(state, *arrayOf<Any?>(arrayOf<Any?>(rotX, 0f, rotY, 0f)))
                        watchReset(view, state)
                    }.onFailure { HookHelper.log("$tag: tilt release failed", it) }
                }
            }

            HookHelper.hookAfter(touchDown) { param ->
                val holder = param.thisObject ?: return@hookAfter
                if (!qs.isInstance(holder) || !HookPrefs.getBoolean(key, false)) return@hookAfter
                val view = holderView(holder) ?: return@hookAfter
                if (view.width <= 0 || view.height <= 0) return@hookAfter
                val event = param.args.getOrNull(0) as? MotionEvent ?: return@hookAfter
                val state = stateOf(view) ?: return@hookAfter
                runCatching {
                    val loc = IntArray(2)
                    view.getLocationOnScreen(loc)
                    val pivot = (if (event.rawY > view.height * 0.5f + loc[1]) 48 else 80) or
                        (if (event.rawX > view.width * 0.5f + loc[0]) 3 else 5)
                    view.pivotX = if ((pivot and 3) == 3) 0f else view.width.toFloat()
                    view.pivotY = if ((pivot and 48) == 48) 0f else view.height.toFloat()
                    watches[view]?.pendingReset = false
                    val targetX = if ((pivot and 48) == 48) -5f else 5f
                    val targetY = if ((pivot and 3) != 3) -5f else 5f
                    animate(state, downEase, targetX, targetY)
                }.onFailure { HookHelper.log("$tag: tilt down failed", it) }
            }
            HookHelper.hookBefore(touchRelease) { param ->
                val holder = param.thisObject ?: return@hookBefore
                if (runCatching { ignoreField.getBoolean(holder) }.getOrDefault(false)) return@hookBefore
                easeToZero(holder, cancelEase, immediate = false)
            }
            HookHelper.hookBefore(touchReleaseNow) { param ->
                val holder = param.thisObject ?: return@hookBefore
                if (runCatching { ignoreField.getBoolean(holder) }.getOrDefault(false)) return@hookBefore
                easeToZero(holder, cancelEase, immediate = true)
            }
            HookHelper.hookAfter(touchTrigger) { param ->
                easeToZero(param.thisObject, triggerEase, immediate = false)
            }
            HookHelper.hookAfter(onStartDrag) { param ->
                val holder = param.thisObject ?: return@hookAfter
                if (!qs.isInstance(holder) || !HookPrefs.getBoolean(key, false)) return@hookAfter
                easeToZero(holder, cancelEase, immediate = false)
            }
            val resetHolder: (HookParam) -> Unit = { param ->
                val holder = param.thisObject
                if (holder != null && qs.isInstance(holder) && HookPrefs.getBoolean(key, false)) {
                    holderView(holder)?.let { view ->
                        watches[view]?.pendingReset = false
                        resetNow(view, stateOf(view))
                    }
                }
            }
            HookHelper.hookAfter(onAttached, callback = resetHolder)
            HookHelper.hookAfter(recycle, callback = resetHolder)

            HookHelper.log("$tag: small tile tilt installed")
        }.onFailure { HookHelper.log("$tag: install failed", it) }
    }

    private class WatchState {
        var pendingReset = false
        var posted = false
        var frames = 0
    }

    companion object {
        const val KEY = "cc_tile_tilt"
        private const val MAX_WATCH_FRAMES = 180
    }
}

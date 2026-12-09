package cn.ianzb.hyperrefine.hook.systemui.glass

import android.animation.ValueAnimator
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.systemui.PluginLoader
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.util.WeakHashMap
import kotlin.math.hypot

/** Adds the small tile's native press light to the rotation-based tile cards. */
class CcCardPressLightHook : BaseHook() {
    override val key = CcGlassKeys.CARD_PRESS_LIGHT

    override fun init() {
        val loader = target.classLoader ?: return
        PluginLoader.register(key, loader, ::install)
    }

    private fun install(loader: ClassLoader) {
        val card = loader.loadClass("miui.systemui.controlcenter.qs.tileview.QSCardItemView")
        val icon = loader.loadClass("miui.systemui.controlcenter.qs.tileview.QSTileItemIconView")
        val holder = loader.loadClass("miui.systemui.controlcenter.panel.main.qs.QSCardViewHolder")
        val rotation = requireNotNull(holder.superclass)
        val scale = loader.loadClass("miui.systemui.controlcenter.panel.main.recyclerview.ScaleItemViewHolder")
        val window = loader.loadClass("miui.systemui.controlcenter.windowview.ControlCenterWindowViewImpl")
        val material = loader.loadClass("miui.systemui.util.MiBackgroundStyle")
        val lightParams = loader.loadClass("miui.systemui.util.LightParams")
        val color = loader.loadClass("miuix.theme.token.ColorBlendToken")
        val bionics = loader.loadClass("miui.systemui.util.BionicsToken")
        val renderer = material.getDeclaredMethod(
            "setMiBackgroundStyle", View::class.java, color, color, java.lang.Float.TYPE,
            bionics, bionics, java.lang.Float.TYPE, java.lang.Boolean.TYPE,
            java.lang.Boolean.TYPE, java.lang.Float.TYPE, lightParams,
        )
        val singleTokenRenderer = material.getDeclaredMethod("setMiBackgroundStyle", View::class.java, color, bionics)
        val updateCard = Reflect.findMethod(card, "animateMaterialBackground", java.lang.Float.TYPE)
        val blendEnabled = Reflect.findMethod(card, "getBackgroundBlendEnabled")
        val isBionics = material.getMethod("isBionicsMode")
        val getFrame = holder.getMethod("getItemFrame")
        val setLight = icon.getMethod("setLightEffectProgress", java.lang.Float.TYPE)
        val getLight = icon.getMethod("getLightEffectProgress")
        val down = rotation.getDeclaredMethod("touchDown", MotionEvent::class.java)
        val releases = listOf("touchRelease", "touchReleaseNow", "touchTrigger").map { rotation.getDeclaredMethod(it) }
        val smallDown = scale.getDeclaredMethod("touchDown", MotionEvent::class.java)

        var current: Press? = null
        var animator: ValueAnimator? = null
        val materialProgress = WeakHashMap<View, Float>()

        fun draw(press: Press, progress: Float) {
            press.progress = progress
            if (press.card.isAttachedToWindow && isBionics.invoke(null) == true) {
                updateCard.invoke(press.card, materialProgress[press.card] ?: 1f)
            }
            for ((neighbor, weight) in press.neighbors) {
                if (neighbor.isAttachedToWindow) setLight.invoke(neighbor, progress * weight)
            }
        }

        fun finish() {
            animator?.cancel()
            animator = null
            val press = current ?: return
            current = null
            press.card.removeOnAttachStateChangeListener(press)
            runCatching {
                if (press.card.isAttachedToWindow && isBionics.invoke(null) == true) {
                    updateCard.invoke(press.card, materialProgress[press.card] ?: 1f)
                }
            }.onFailure { HookHelper.log("$tag: card light reset failed", it) }
            for ((neighbor, _) in press.neighbors) {
                // A recycled icon can detach before the card finishes its release animation.
                runCatching { setLight.invoke(neighbor, 0f) }
                    .onFailure { HookHelper.log("$tag: nearby icon light reset failed", it) }
            }
        }

        fun animate(to: Float) {
            val press = current ?: return
            animator?.cancel()
            if (press.progress == to) {
                if (to == 0f) finish()
                return
            }
            animator = ValueAnimator.ofFloat(press.progress, to).apply {
                duration = if (to == 0f) 180L else 130L
                addUpdateListener {
                    if (current !== press) return@addUpdateListener
                    runCatching {
                        if (!HookPrefs.getBoolean(key, false) || it.animatedFraction == 1f && to == 0f) {
                            finish()
                        } else {
                            draw(press, it.animatedValue as Float)
                        }
                    }.onFailure {
                        HookHelper.log("$tag: press light update failed", it)
                        finish()
                    }
                }
                start()
            }
        }

        HookHelper.deoptimize(updateCard)
        Reflect.findMethodIfExists(
            material, "setMiBackgroundStyle\$default",
            *renderer.parameterTypes, Integer.TYPE, Any::class.java,
        )?.let(HookHelper::deoptimize)
        HookHelper.hookBefore(singleTokenRenderer) { param ->
            val view = param.args[0] as? View ?: return@hookBefore
            if (card.isInstance(view) && param.args[2] != null) materialProgress.remove(view)
        }
        HookHelper.hookBefore(renderer) { param ->
            val view = param.args[0] as? View ?: return@hookBefore
            if (!card.isInstance(view)) return@hookBefore
            materialProgress[view] = param.args[6] as Float
            val press = current ?: return@hookBefore
            if (view !== press.card || press.progress <= 0f) return@hookBefore
            // Preserve the native material transition and only populate its press-light arguments.
            param.setArg(8, true)
            param.setArg(9, press.progress)
        }
        HookHelper.hookAfter(down) { param ->
            val owner = param.thisObject ?: return@hookAfter
            if (!holder.isInstance(owner) || !HookPrefs.getBoolean(key, false)) return@hookAfter
            val view = getFrame.invoke(owner) as? View ?: return@hookAfter
            if (!card.isInstance(view) || blendEnabled.invoke(view) != true || isBionics.invoke(null) != true) {
                return@hookAfter
            }
            val event = param.args.firstOrNull() as? MotionEvent ?: return@hookAfter
            val root = generateSequence(view) { it.parent as? View }.firstOrNull(window::isInstance) as? ViewGroup
                ?: return@hookAfter
            finish()
            val neighbors = nearbyIcons(root, icon, event.rawX, event.rawY).filter { (neighbor, _) ->
                getLight.invoke(neighbor) == 0f
            }
            val press = Press(view, neighbors) { finish() }
            current = press
            view.addOnAttachStateChangeListener(press)
            animate(1f)
        }
        for (release in releases) {
            HookHelper.hookBefore(release) { param ->
                val owner = param.thisObject ?: return@hookBefore
                val press = current ?: return@hookBefore
                if (!holder.isInstance(owner) || getFrame.invoke(owner) !== press.card) return@hookBefore
                if (release.name == "touchReleaseNow") finish() else animate(0f)
            }
        }
        HookHelper.hookBefore(smallDown) { finish() }
        HookHelper.log("$tag: native card and nearby tile light installed")
    }

    private class Press(
        val card: View,
        val neighbors: List<Pair<View, Float>>,
        val detach: () -> Unit,
    ) : View.OnAttachStateChangeListener {
        var progress = 0f
        override fun onViewAttachedToWindow(view: View) = Unit
        override fun onViewDetachedFromWindow(view: View) = detach()
    }

    private fun nearbyIcons(root: ViewGroup, iconType: Class<*>, x: Float, y: Float): List<Pair<View, Float>> {
        val nearby = ArrayList<Pair<View, Float>>()
        val position = IntArray(2)
        val radius = root.resources.displayMetrics.density * 180f
        fun collect(view: View) {
            if (view.visibility != View.VISIBLE || !view.isAttachedToWindow) return
            if (iconType.isInstance(view) && view.width > 0 && view.height > 0) {
                view.getLocationOnScreen(position)
                val dx = x - (position[0] + view.width / 2f)
                val dy = y - (position[1] + view.height / 2f)
                val weight = (1f - hypot(dx, dy) / radius).coerceIn(0f, 1f)
                if (weight > 0f) nearby += view to (weight * 0.65f)
                return
            }
            if (view is ViewGroup) for (index in 0 until view.childCount) collect(view.getChildAt(index))
        }
        collect(root)
        return nearby
    }
}

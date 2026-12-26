package cn.ianzb.hyperrefine.hook.sogou

import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowManager.LayoutParams
import android.widget.PopupWindow
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.device.DeviceType
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.ref.WeakReference
import kotlin.math.abs

class SogouPhrasePopupOffsetHook : BaseHook() {
    override val key = SogouImeKeys.PHRASE_POPUP_OFFSET_FIX
    override val deviceScope = setOf(DeviceType.PAD)

    private var loggedAlignment = false

    override fun init() {
        val cls = PopupWindow::class.java
        val rootField = cls.getDeclaredField("mParentRootView").apply { isAccessible = true }
        val invoke = cls.getDeclaredMethod("invokePopup", LayoutParams::class.java)
        SogouPhrasePopupPlugin.install(target.classLoader)
        HookHelper.deoptimize(invoke)
        HookHelper.deoptimize(cls.getDeclaredMethod(
            "showAtLocation", android.os.IBinder::class.java, Integer.TYPE, Integer.TYPE, Integer.TYPE,
        ))
        HookHelper.hookBefore(invoke) { param ->
            val popup = param.thisObject as? PopupWindow ?: return@hookBefore
            if (popup.javaClass.name != SogouPhrasePopupPlugin.POPUP_CLASS ||
                !HookPrefs.getBoolean(key, false)
            ) return@hookBefore
            val lp = param.args.firstOrNull() as? LayoutParams ?: return@hookBefore
            if (lp.type != LayoutParams.TYPE_APPLICATION_SUB_PANEL || lp.x != 0) return@hookBefore
            val root = (rootField.get(popup) as? WeakReference<*>)?.get() as? View ?: return@hookBefore
            if (!root.isAttachedToWindow || root.windowToken != lp.token) return@hookBefore
            val nav = root.rootWindowInsets?.getInsets(WindowInsets.Type.navigationBars())?.bottom
                ?: return@hookBefore
            if (nav <= 0 || nav > 96 * root.resources.displayMetrics.density) return@hookBefore
            val y = phrasePopupY(root.width, root.height, lp.width, lp.height,
                lp.gravity and Gravity.VERTICAL_GRAVITY_MASK, lp.y, nav) ?: return@hookBefore

            // WindowLayout applies gravity in the parent, then clamps to the display frame.
            // Preserve top/side protection and the popup's own size and touch bounds.
            val sides = lp.fitInsetsSides
            lp.fitInsetsSides = sides and WindowInsets.Side.BOTTOM.inv()
            lp.y = y
            if (!loggedAlignment) {
                loggedAlignment = true
                HookHelper.log("$tag: parent=${root.width}x${root.height} popup=${lp.width}x${lp.height} " +
                    "y=$y nav=$nav sides=$sides->${lp.fitInsetsSides}")
            }
        }
    }
}

internal fun phrasePopupY(
    parentWidth: Int, parentHeight: Int, width: Int, height: Int, vertical: Int, y: Int, nav: Int,
): Int? {
    if (parentWidth <= 0 || nav <= 0 || height <= nav || height >= parentHeight) return null
    if (width != ViewGroup.LayoutParams.MATCH_PARENT && (width <= 0 || abs(width - parentWidth) > 2)) return null
    val bottomGap = when (vertical) {
        Gravity.TOP, 0 -> if (y > 0) parentHeight - height - y else return null
        Gravity.BOTTOM -> y
        else -> return null
    }
    if (bottomGap != 0 && bottomGap != nav) return null
    return if (vertical == Gravity.BOTTOM) 0 else parentHeight - height
}

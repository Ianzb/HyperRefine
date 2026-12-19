package cn.ianzb.hyperrefine.hook.appfont

import android.graphics.Paint
import android.graphics.Typeface
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.util.Collections
import java.util.WeakHashMap

/**
 * 按应用字重：在系统原字重基础上叠加偏移（配置值 - 400），并记录已派生 Typeface，
 * 避免同一 Typeface 被反复 setTypeface 时重复叠加。
 */
class AppFontWeightHook(private val weight: Int) : BaseHook() {

    override val key: String = AppFontKeys.WEIGHT_KEY
    override val tag: String = "AppFontWeightHook"

    override fun init() {
        val delta = weight - AppFontKeys.DEFAULT_WEIGHT
        if (delta == 0) return
        val lock = Any()
        val baseToDerived = WeakHashMap<Typeface, Typeface>()
        val derivedTypefaces = Collections.newSetFromMap(WeakHashMap<Typeface, Boolean>())

        fun mapTypeface(base: Typeface): Typeface = synchronized(lock) {
            if (base in derivedTypefaces) return@synchronized base
            baseToDerived[base]?.let { return@synchronized it }
            val originalWeight = runCatching { base.weight }.getOrDefault(AppFontKeys.DEFAULT_WEIGHT)
            val targetWeight = (originalWeight + delta).coerceIn(1, 1000)
            if (targetWeight == originalWeight) return@synchronized base
            val derived = runCatching {
                Typeface.create(base, targetWeight, base.isItalic)
            }.getOrNull() ?: return@synchronized base
            if (derived === base) return@synchronized base
            baseToDerived[base] = derived
            derivedTypefaces.add(derived)
            derived
        }

        val setTypeface = Paint::class.java.getDeclaredMethod("setTypeface", Typeface::class.java)
        setTypeface.isAccessible = true
        HookHelper.hookBefore(setTypeface) { param ->
            val base = param.args[0] as? Typeface ?: return@hookBefore
            val mapped = mapTypeface(base)
            if (mapped !== base) param.setArg(0, mapped)
        }
        HookHelper.log("$tag: weight=$weight (delta=$delta)")
    }
}

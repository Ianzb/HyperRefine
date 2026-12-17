package cn.ianzb.hyperrefine.hook.appfont

import android.content.res.Configuration
import android.content.res.Resources
import android.util.DisplayMetrics
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Field
import java.lang.reflect.Method
import kotlin.math.abs

/**
 * 按应用字体大小：在目标应用自己的 Resources / ResourcesImpl 返回值上叠加系统字体缩放。
 *
 * Android 17 的 TypedValue.applyDimension 在 fontScale 进入非线性区间时优先使用
 * DisplayMetrics.fontScaleConverter，且配置更新会重算 scaledDensity 与 converter；
 * 因此这里同步维护两者，并在每次 getter 调用时按当前系统 fontScale 重新计算。
 */
class AppFontScaleHook(private val scale: Float) : BaseHook() {

    override val key: String = AppFontKeys.SCALE_KEY
    override val tag: String = "AppFontScaleHook"

    private val converterField: Field? = runCatching {
        DisplayMetrics::class.java.getDeclaredField("fontScaleConverter").apply { isAccessible = true }
    }.getOrNull()

    private val forScaleMethod: Method? = runCatching {
        Class.forName("android.content.res.FontScaleConverter")
            .getMethod("forScale", Float::class.javaPrimitiveType)
    }.getOrNull()

    @Volatile
    private var cachedConverterScale = Float.NaN

    @Volatile
    private var cachedConverter: Any? = null

    @Volatile
    private var converterDisabled = false

    override fun init() {
        if (abs(scale - AppFontKeys.DEFAULT_SCALE) < EPS) return
        val systemResources = Resources.getSystem()
        val systemImpl = runCatching {
            val field = Resources::class.java.getDeclaredField("mResourcesImpl").apply { isAccessible = true }
            field.get(systemResources)
        }.getOrNull()

        fun effectiveScale(): Float {
            val systemScale = runCatching { systemResources.configuration.fontScale }
                .getOrNull()
                ?.takeIf { it.isFinite() && it > 0f }
                ?: 1f
            return (systemScale * scale).coerceIn(MIN_EFFECTIVE, MAX_EFFECTIVE)
        }

        fun converterFor(effective: Float): Any? {
            val method = forScaleMethod ?: return null
            if (abs(effective - cachedConverterScale) < EPS) return cachedConverter
            val converter = runCatching { method.invoke(null, effective) }.getOrNull()
            cachedConverterScale = effective
            cachedConverter = converter
            return converter
        }

        fun applyMetrics(metrics: DisplayMetrics, effective: Float) {
            val density = metrics.density
            if (density.isFinite() && density > 0f) {
                val targetScaled = density * effective
                if (abs(metrics.scaledDensity - targetScaled) >= EPS) {
                    metrics.scaledDensity = targetScaled
                }
            }
            if (converterDisabled) return
            val field = converterField
            if (field == null) {
                converterDisabled = true
                HookHelper.log("$tag: DisplayMetrics.fontScaleConverter missing, linear fallback")
                return
            }
            val desired = converterFor(effective)
            val current = runCatching { field.get(metrics) }.getOrElse {
                converterDisabled = true
                HookHelper.log("$tag: read fontScaleConverter failed, linear fallback", it)
                return
            }
            if (current !== desired) {
                runCatching { field.set(metrics, desired) }.onFailure {
                    converterDisabled = true
                    HookHelper.log("$tag: write fontScaleConverter failed, linear fallback", it)
                }
            }
        }

        fun applyConfiguration(config: Configuration, effective: Float) {
            if (abs(config.fontScale - effective) >= EPS) {
                config.fontScale = effective
            }
        }

        HookHelper.findAndHookMethodAfter(Resources::class.java, "getConfiguration") { param ->
            val resources = param.thisObject as? Resources ?: return@findAndHookMethodAfter
            if (resources === systemResources) return@findAndHookMethodAfter
            val config = param.result as? Configuration ?: return@findAndHookMethodAfter
            applyConfiguration(config, effectiveScale())
        }

        HookHelper.findAndHookMethodAfter(Resources::class.java, "getDisplayMetrics") { param ->
            val resources = param.thisObject as? Resources ?: return@findAndHookMethodAfter
            if (resources === systemResources) return@findAndHookMethodAfter
            val metrics = param.result as? DisplayMetrics ?: return@findAndHookMethodAfter
            applyMetrics(metrics, effectiveScale())
        }

        if (systemImpl != null) {
            val implClass = runCatching {
                Class.forName("android.content.res.ResourcesImpl")
            }.onFailure {
                HookHelper.log("$tag: ResourcesImpl class unresolved, Resources hooks only", it)
            }.getOrNull()

            if (implClass != null) {
                fun hookImplGetter(name: String, apply: (Any?) -> Unit) {
                    runCatching {
                        val method = implClass.getDeclaredMethod(name).apply { isAccessible = true }
                        HookHelper.hookAfter(method) { param ->
                            if (param.thisObject !== systemImpl) apply(param.result)
                        }
                    }.onFailure {
                        HookHelper.log("$tag: ResourcesImpl.$name hook failed, skipped", it)
                    }
                }

                hookImplGetter("getDisplayMetrics") { result ->
                    (result as? DisplayMetrics)?.let { applyMetrics(it, effectiveScale()) }
                }
                hookImplGetter("getMetrics") { result ->
                    (result as? DisplayMetrics)?.let { applyMetrics(it, effectiveScale()) }
                }
                hookImplGetter("getConfiguration") { result ->
                    (result as? Configuration)?.let { applyConfiguration(it, effectiveScale()) }
                }
            }
        } else {
            HookHelper.log("$tag: system ResourcesImpl unresolved, Resources hooks only")
        }

        HookHelper.log(
            "$tag: appScale=$scale effective=${effectiveScale()} " +
                "converter=${if (converterField != null && forScaleMethod != null) "on" else "off"}"
        )
    }

    companion object {
        private const val EPS = 0.0001f
        private const val MIN_EFFECTIVE = 0.3f
        private const val MAX_EFFECTIVE = 4f
    }
}

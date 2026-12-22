package cn.ianzb.hyperrefine.hook.camera

import android.util.SparseArray
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method

/**
 * 自定义水印：覆盖水印数据提供方法返回的 `SparseArray<String[]>`。
 *
 * DexKit 按「无参、返回 SparseArray、方法签名注解含 Ljava/lang/String;」定位全部水印数据方法；
 * 仅在开关开启且品牌/型号清洗后均非空时覆盖，否则保持宿主原行为。
 */
class CustomWatermarkHook : BaseHook() {

    override val key: String = CameraKeys.CUSTOM_WATERMARK_ENABLE

    override val keys: List<String> = listOf(
        CameraKeys.CUSTOM_WATERMARK_ENABLE,
        CameraKeys.CUSTOM_WATERMARK_BRAND,
        CameraKeys.CUSTOM_WATERMARK_MODEL,
    )

    override fun useDexKit(): Boolean = true

    private var watermarkMethods: List<Method> = emptyList()

    override fun initDexKit(): Boolean {
        watermarkMethods = requiredMemberList<Method>("camera_watermark_providers") { bridge ->
            bridge.findMethod {
                matcher {
                    returnType(SparseArray::class.java)
                    paramCount(0)
                    annotations {
                        add { usingStrings("Ljava/lang/String;") }
                    }
                }
            }
        }
        watermarkMethods.forEach { method ->
            check(
                method.parameterCount == 0 &&
                    method.returnType == SparseArray::class.java
            ) { "$tag: unexpected watermark provider signature: ${method.name}" }
        }
        return true
    }

    override fun init() {
        check(watermarkMethods.isNotEmpty()) { "$tag: no watermark providers resolved" }
        watermarkMethods.forEach { method ->
            HookHelper.hookBefore(method) { param ->
                try {
                    if (!HookPrefs.getBoolean(CameraKeys.CUSTOM_WATERMARK_ENABLE, false)) {
                        return@hookBefore
                    }
                    val text = CameraWatermarkPolicy.resolve(
                        HookPrefs.getString(
                            CameraKeys.CUSTOM_WATERMARK_BRAND,
                            CameraKeys.DEFAULT_CUSTOM_WATERMARK_BRAND,
                        ),
                        HookPrefs.getString(
                            CameraKeys.CUSTOM_WATERMARK_MODEL,
                            CameraKeys.DEFAULT_CUSTOM_WATERMARK_MODEL,
                        ),
                    ) ?: return@hookBefore
                    val result = SparseArray<Array<String>>(1)
                    result.put(0, arrayOf(text.brand, text.model))
                    param.setResultValue(result)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: watermark provider failed: ${method.name}", t)
                }
            }
        }
    }
}

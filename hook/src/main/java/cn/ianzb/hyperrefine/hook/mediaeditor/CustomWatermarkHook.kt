package cn.ianzb.hyperrefine.hook.mediaeditor

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 自定义水印：覆盖水印名称计算方法返回的自定义品牌 + 型号文本。
 *
 * DexKit 锚点：声明类含日志串 `check geocode selectable`，方法为静态、返回 `String`、
 * 3 个参数且调用 `String.hashCode()`；仅当开关开启且品牌/型号清洗后均非空时覆盖，
 * 否则保持宿主原水印。锚点缺失或签名不符时安装失败。
 */
class CustomWatermarkHook : BaseHook() {

    override val key: String = MediaEditorKeys.CUSTOM_WATERMARK_ENABLE

    override val keys: List<String> = listOf(
        MediaEditorKeys.CUSTOM_WATERMARK_ENABLE,
        MediaEditorKeys.CUSTOM_WATERMARK_BRAND,
        MediaEditorKeys.CUSTOM_WATERMARK_MODEL,
    )

    override fun useDexKit(): Boolean = true

    private var watermarkNameMethod: Method? = null

    override fun initDexKit(): Boolean {
        val method = requiredMember<Method>("watermark_name_method") { bridge ->
            val classes = bridge.findClass {
                matcher {
                    addUsingString(GEOCODE_MARKER, StringMatchType.Contains)
                }
            }
            val methods = bridge.findMethod {
                searchInClass(classes)
                matcher {
                    addInvoke(STRING_HASH_CODE_INVOKE)
                    returnType(String::class.java)
                    paramCount(3)
                }
            }
            if (methods.size != 1) {
                throw NoSuchMethodException("$tag: expected 1 watermark name method, got ${methods.size}")
            }
            methods[0]
        }
        check(
            Modifier.isStatic(method.modifiers) &&
                method.returnType == String::class.java &&
                method.parameterCount == 3 &&
                method.parameterTypes[2] == Boolean::class.javaPrimitiveType
        ) { "$tag: unexpected watermark name signature: ${method.name}" }
        watermarkNameMethod = method
        return true
    }

    override fun init() {
        val method = checkNotNull(watermarkNameMethod) { "$tag: watermark name method not resolved" }
        HookHelper.hookBefore(method) { param ->
            try {
                if (!HookPrefs.getBoolean(MediaEditorKeys.CUSTOM_WATERMARK_ENABLE, false)) {
                    return@hookBefore
                }
                val text = MediaEditorPolicy.buildWatermarkText(
                    HookPrefs.getString(
                        MediaEditorKeys.CUSTOM_WATERMARK_BRAND,
                        MediaEditorKeys.DEFAULT_CUSTOM_WATERMARK_BRAND,
                    ),
                    HookPrefs.getString(
                        MediaEditorKeys.CUSTOM_WATERMARK_MODEL,
                        MediaEditorKeys.DEFAULT_CUSTOM_WATERMARK_MODEL,
                    ),
                ) ?: return@hookBefore
                param.setResultValue(text)
            } catch (t: Throwable) {
                HookHelper.log("$tag: watermark name override failed", t)
            }
        }
    }

    private companion object {
        const val GEOCODE_MARKER = "check geocode selectable"
        const val STRING_HASH_CODE_INVOKE = "Ljava/lang/String;->hashCode()I"
    }
}

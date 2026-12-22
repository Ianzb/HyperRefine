package cn.ianzb.hyperrefine.hook.voiceassist

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import org.luckypray.dexkit.query.enums.StringMatchType
import java.lang.reflect.Constructor
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 移除屏幕翻译结果上的「AI 生成」水印。
 *
 * 当前版本的屏幕翻译文本配置数据类通过 `TextConfig(text=` 的 `toString` 标记定位，
 * 其主构造器与默认参数合成构造器的第一个参数均为文本内容 `String`。
 * 开关开启时，仅当第一个参数精确等于 `"AI 生成"` 时替换为单个空格，
 * 其他任何文本（包括包含该子串的更长文本）保持原样；关闭时不干预。
 *
 * 类结构校验（非接口、仅一个非静态 `String` 字段、至少一个公开且首参为 `String`
 * 的构造器）在安装前完成；锚点缺失或结构不符时抛出异常、不安装回调（fail-closed）。
 *
 * 目标进程：`com.miui.voiceassist`。
 */
class VoiceAssistRemoveScreenTranslationAiMarkHook : BaseHook() {

    override val key: String = VoiceAssistScreenTranslationKeys.REMOVE_SCREEN_TRANSLATION_AI_MARK

    override fun useDexKit(): Boolean = true

    private var textConstructors: List<Constructor<*>> = emptyList()

    private val appliedLogged = AtomicBoolean(false)

    override fun initDexKit(): Boolean {
        val clazz = requiredMember<Class<*>>("screen_translation_text_config") { bridge ->
            bridge.findClass {
                matcher {
                    addUsingString(TEXT_CONFIG_MARKER, StringMatchType.Equals)
                }
            }.singleOrNull()
                ?: throw IllegalStateException("$tag: TextConfig class not found")
        }
        verifyTextConfigClass(clazz)
        val constructors = textStringConstructors(clazz)
        check(constructors.isNotEmpty()) { "$tag: no String-first TextConfig constructor found" }
        textConstructors = constructors
        HookHelper.log("$tag: resolved ${clazz.name} with ${constructors.size} constructors")
        return true
    }

    override fun init() {
        for (constructor in textConstructors) {
            try {
                HookHelper.hookBefore(constructor) { param ->
                    try {
                        if (!HookPrefs.getBoolean(key, false)) return@hookBefore
                        val original = param.args.getOrNull(0) as? String ?: return@hookBefore
                        val resolved = resolveText(original, true) ?: return@hookBefore
                        if (resolved != original) {
                            param.setArg(0, resolved)
                            if (appliedLogged.compareAndSet(false, true)) {
                                HookHelper.log("$tag: screen translation AI mark removed")
                            }
                        }
                    } catch (t: Throwable) {
                        HookHelper.log("$tag: screen translation AI mark override failed", t)
                    }
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: hook TextConfig constructor failed", t)
            }
        }
    }

    companion object {
        internal const val TEXT_CONFIG_MARKER = "TextConfig(text="
        internal const val AI_MARK_TEXT = "AI 生成"
        internal const val AI_MARK_REPLACEMENT = " "

        /** 开关开启且文本精确为水印文案时替换为空格，其余情况返回原文。 */
        internal fun resolveText(text: String?, enabled: Boolean): String? = when {
            text == null -> null
            enabled && text == AI_MARK_TEXT -> AI_MARK_REPLACEMENT
            else -> text
        }

        /** 返回所有首参为 `String` 的构造器（含默认参数合成构造器）。 */
        internal fun textStringConstructors(clazz: Class<*>): List<Constructor<*>> =
            clazz.declaredConstructors.filter { constructor ->
                constructor.parameterCount > 0 &&
                    constructor.parameterTypes[0] == String::class.java
            }

        internal fun verifyTextConfigClass(clazz: Class<*>) {
            require(!clazz.isInterface) {
                "unexpected interface ${clazz.name}"
            }
            val stringFields = clazz.declaredFields.filter { field ->
                !Modifier.isStatic(field.modifiers) && field.type == String::class.java
            }
            require(stringFields.size == 1) {
                "unexpected String field count ${stringFields.size} in ${clazz.name}"
            }
            val constructors = textStringConstructors(clazz)
            require(constructors.isNotEmpty()) {
                "no String-first constructor in ${clazz.name}"
            }
            require(constructors.all { Modifier.isPublic(it.modifiers) }) {
                "non-public String-first constructor in ${clazz.name}"
            }
        }
    }
}

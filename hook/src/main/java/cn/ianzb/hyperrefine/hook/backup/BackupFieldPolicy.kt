package cn.ianzb.hyperrefine.hook.backup

import java.lang.reflect.Field
import java.lang.reflect.Modifier

/**
 * 备份设置页国际版标志字段的选择规则。
 *
 * 优先使用清晰命名的字段；混淆后仅接受唯一的可写静态布尔字段，无法确认时返回 null。
 */
object BackupFieldPolicy {

    const val PREFERRED_FIELD_NAME = "IS_INTERNATIONAL"

    fun isWritableStaticBoolean(field: Field): Boolean =
        Modifier.isStatic(field.modifiers) &&
            !Modifier.isFinal(field.modifiers) &&
            (field.type == Boolean::class.javaPrimitiveType || field.type == Boolean::class.javaObjectType)

    fun selectInternationalFlag(type: Class<*>): Field? {
        val named = runCatching { type.getDeclaredField(PREFERRED_FIELD_NAME) }.getOrNull()
        if (named != null) return named.takeIf(::isWritableStaticBoolean)
        return type.declaredFields.filter(::isWritableStaticBoolean).singleOrNull()
    }
}

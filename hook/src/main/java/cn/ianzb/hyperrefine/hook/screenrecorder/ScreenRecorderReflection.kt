package cn.ianzb.hyperrefine.hook.screenrecorder

import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object ScreenRecorderReflection {
    fun requireClass(name: String, classLoader: ClassLoader?): Class<*> =
        Reflect.findClassIfExists(name, classLoader)
            ?: throw IllegalStateException("missing anchor class: $name")

    fun requireMethod(
        clazz: Class<*>,
        name: String,
        returnType: Class<*>,
        parameterTypes: List<Class<*>> = emptyList(),
        static: Boolean,
        public: Boolean? = null,
    ): Method {
        val method = runCatching {
            clazz.getDeclaredMethod(name, *parameterTypes.toTypedArray())
        }.getOrElse {
            throw IllegalStateException(
                "missing anchor method: ${clazz.name}#$name(${parameterTypes.joinToString { it.name }})",
                it,
            )
        }
        check(method.returnType == returnType) {
            "unexpected return type for ${clazz.name}#$name: ${method.returnType.name}"
        }
        check(method.parameterTypes.contentEquals(parameterTypes.toTypedArray())) {
            "unexpected parameters for ${clazz.name}#$name"
        }
        check(Modifier.isStatic(method.modifiers) == static) {
            "unexpected static modifier for ${clazz.name}#$name"
        }
        if (public != null) {
            check(Modifier.isPublic(method.modifiers) == public) {
                "unexpected visibility for ${clazz.name}#$name"
            }
        }
        check(!Modifier.isAbstract(method.modifiers) && !Modifier.isNative(method.modifiers)) {
            "unhookable method: ${clazz.name}#$name"
        }
        check(!method.isBridge && !method.isSynthetic) {
            "unexpected bridge or synthetic method: ${clazz.name}#$name"
        }
        method.isAccessible = true
        return method
    }

    fun requireField(
        clazz: Class<*>,
        name: String,
        expectedType: Class<*>? = null,
        static: Boolean? = null,
        public: Boolean? = null,
    ): Field {
        val field = runCatching {
            clazz.getDeclaredField(name)
        }.getOrElse {
            throw IllegalStateException("missing anchor field: ${clazz.name}#$name", it)
        }
        if (expectedType != null) {
            check(field.type == expectedType) {
                "unexpected field type for ${clazz.name}#$name: ${field.type.name}"
            }
        }
        if (static != null) {
            check(Modifier.isStatic(field.modifiers) == static) {
                "unexpected static modifier for ${clazz.name}#$name"
            }
        }
        if (public != null) {
            check(Modifier.isPublic(field.modifiers) == public) {
                "unexpected visibility for ${clazz.name}#$name"
            }
        }
        field.isAccessible = true
        return field
    }
}

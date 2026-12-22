package cn.ianzb.hyperrefine.hook.market

import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object B3MarketReflection {
    fun requireClass(name: String, classLoader: ClassLoader?): Class<*> =
        Reflect.findClassIfExists(name, classLoader)
            ?: throw IllegalStateException("missing anchor class: $name")

    fun requireMethod(
        clazz: Class<*>,
        name: String,
        returnType: Class<*>,
        parameterTypes: List<Class<*>> = emptyList(),
        static: Boolean,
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
        check(!Modifier.isAbstract(method.modifiers) && !Modifier.isNative(method.modifiers)) {
            "unhookable method: ${clazz.name}#$name"
        }
        check(!method.isBridge && !method.isSynthetic) {
            "unexpected bridge or synthetic method: ${clazz.name}#$name"
        }
        method.isAccessible = true
        return method
    }

    fun requireConstructor(clazz: Class<*>, parameterTypes: List<Class<*>> = emptyList()): Constructor<*> {
        val constructor = runCatching {
            clazz.getDeclaredConstructor(*parameterTypes.toTypedArray())
        }.getOrElse {
            throw IllegalStateException(
                "missing anchor constructor: ${clazz.name}(${parameterTypes.joinToString { it.name }})",
                it,
            )
        }
        check(!Modifier.isAbstract(clazz.modifiers)) { "abstract class: ${clazz.name}" }
        check(!constructor.isSynthetic) { "unexpected synthetic constructor: ${clazz.name}" }
        constructor.isAccessible = true
        return constructor
    }

    fun requireField(clazz: Class<*>, name: String, expectedType: Class<*>): Field {
        val field = runCatching { clazz.getDeclaredField(name) }.getOrElse {
            throw IllegalStateException("missing anchor field: ${clazz.name}#$name", it)
        }
        check(!Modifier.isStatic(field.modifiers)) { "field is static: ${clazz.name}#$name" }
        check(expectedType.isAssignableFrom(field.type)) {
            "unexpected field type for ${clazz.name}#$name: ${field.type.name}"
        }
        field.isAccessible = true
        return field
    }

    fun requireStaticStringField(clazz: Class<*>, name: String): Field {
        val field = runCatching { clazz.getDeclaredField(name) }.getOrElse {
            throw IllegalStateException("missing anchor field: ${clazz.name}#$name", it)
        }
        check(Modifier.isStatic(field.modifiers)) { "field is not static: ${clazz.name}#$name" }
        check(field.type == String::class.java) { "field is not String: ${clazz.name}#$name" }
        field.isAccessible = true
        return field
    }
}

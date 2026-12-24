package cn.ianzb.hyperrefine.hook.packageinstaller

import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

internal object PackageInstallerAdditionalReflection {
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

    fun hierarchyFields(clazz: Class<*>): List<Field> {
        val fields = ArrayList<Field>()
        var current: Class<*>? = clazz
        while (current != null) {
            fields += current.declaredFields
            current = current.superclass
        }
        return fields
    }

    fun hierarchyMethods(clazz: Class<*>): List<Method> {
        val methods = ArrayList<Method>()
        var current: Class<*>? = clazz
        while (current != null) {
            methods += current.declaredMethods
            current = current.superclass
        }
        return methods
    }
}

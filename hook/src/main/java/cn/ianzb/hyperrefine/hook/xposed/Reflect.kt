package cn.ianzb.hyperrefine.hook.xposed

import java.lang.ref.WeakReference
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap

/**
 * 常用反射工具，便于在 hook 代码里定位类 / 方法 / 字段。
 *
 * 查找结果按类缓存，避免高频回调反复调用 `getDeclaredMethods()` / `getDeclaredFields()`。
 * 缓存使用 [ClassValue] 绑定目标类生命周期，热路径线程缓存只保存弱引用与基础类型，
 * 不持有类加载器强引用，插件重载后旧缓存可随目标类回收。
 */
object Reflect {

    private val fieldCache = object : ClassValue<ConcurrentHashMap<String, Field>>() {
        override fun computeValue(type: Class<*>): ConcurrentHashMap<String, Field> =
            ConcurrentHashMap()
    }
    private val inheritedFieldCache = object : ClassValue<ConcurrentHashMap<String, Field>>() {
        override fun computeValue(type: Class<*>): ConcurrentHashMap<String, Field> =
            ConcurrentHashMap()
    }
    private data class MethodLookupKey(
        val name: String,
        val static: Boolean,
        val argc: Int,
    )

    private val methodCache = object : ClassValue<ConcurrentHashMap<MethodLookupKey, List<Method>>>() {
        override fun computeValue(type: Class<*>): ConcurrentHashMap<MethodLookupKey, List<Method>> =
            ConcurrentHashMap()
    }
    private val constructorCache = object : ClassValue<ConcurrentHashMap<Int, List<Constructor<*>>>>() {
        override fun computeValue(type: Class<*>): ConcurrentHashMap<Int, List<Constructor<*>>> =
            ConcurrentHashMap()
    }

    private const val FAST_METHOD_SLOT_COUNT = 8
    private const val FAST_METHOD_CLASS = 0
    private const val FAST_METHOD_NAME = 1
    private const val FAST_METHOD_STATIC = 2
    private const val FAST_METHOD_ARGC = 3
    private const val FAST_METHOD_ARG0 = 4
    private const val FAST_METHOD_ARG1 = 5
    private const val FAST_METHOD_ARG2 = 6
    private const val FAST_METHOD_TARGET = 7

    private const val FAST_FIELD_ENTRIES = 4
    private const val FAST_FIELD_STRIDE = 3
    private const val FAST_FIELD_NEXT = FAST_FIELD_ENTRIES * FAST_FIELD_STRIDE
    private const val FAST_FIELD_SLOT_COUNT = FAST_FIELD_NEXT + 1

    /**
     * 线程缓存值使用 bootstrap 类数组，元素仅放 WeakReference 与基础类型，
     * 避免 ThreadLocalMap 在插件类加载器重载后滞留旧类。
     */
    private val lastMethod = ThreadLocal.withInitial { arrayOfNulls<Any>(FAST_METHOD_SLOT_COUNT) }
    private val lastField = ThreadLocal.withInitial { arrayOfNulls<Any>(FAST_FIELD_SLOT_COUNT) }

    private fun defaultClassLoader(): ClassLoader =
        Thread.currentThread().contextClassLoader ?: ClassLoader.getSystemClassLoader()

    fun findClass(name: String, classLoader: ClassLoader? = null): Class<*> =
        Class.forName(name, false, classLoader ?: defaultClassLoader())

    fun findClassIfExists(name: String, classLoader: ClassLoader? = null): Class<*>? =
        runCatching { findClass(name, classLoader) }.getOrNull()

    /**
     * 依次用 libxposed 提供的加载器、线程上下文、当前 Application 与系统加载器尝试加载目标类。
     *
     * 部分应用的类分布在独立拆分包类加载器或自定义 ClassLoader 中，只用一个加载器会抛
     * `ClassNotFoundException`。
     */
    @android.annotation.SuppressLint("PrivateApi")
    fun loadTargetClass(name: String, classLoader: ClassLoader?): Class<*> {
        val candidates = buildList {
            classLoader?.let(::add)
            Thread.currentThread().contextClassLoader?.let(::add)
            runCatching {
                Class.forName("android.app.ActivityThread")
                    .getMethod("currentApplication")
                    .invoke(null)
                    ?.javaClass
                    ?.classLoader
                    ?.let(::add)
            }
            ClassLoader.getSystemClassLoader()?.let(::add)
        }
        var last: Throwable? = null
        val tried = ArrayList<String>(candidates.size)
        for (candidate in candidates) {
            try {
                return Class.forName(name, false, candidate)
            } catch (t: Throwable) {
                last = t
                tried += candidate.javaClass.simpleName + "@" +
                    Integer.toHexString(System.identityHashCode(candidate))
            }
        }
        throw ClassNotFoundException("$name via $tried", last)
    }

    fun findMethod(clazz: Class<*>, name: String, vararg parameterTypes: Class<*>): Method {
        val method = clazz.getDeclaredMethod(name, *parameterTypes)
        method.isAccessible = true
        return method
    }

    fun findMethodIfExists(clazz: Class<*>, name: String, vararg parameterTypes: Class<*>): Method? =
        runCatching { findMethod(clazz, name, *parameterTypes) }.getOrNull()

    fun findField(clazz: Class<*>, name: String): Field {
        val byName = fieldCache.get(clazz)
        byName[name]?.let { return it }
        val field = clazz.getDeclaredField(name)
        field.isAccessible = true
        return byName.putIfAbsent(name, field) ?: field
    }

    fun callMethod(instance: Any, name: String, vararg args: Any?): Any? {
        val method = bestMatch(instance.javaClass, name, args, static = false)
            ?: throw NoSuchMethodException("${instance.javaClass.name}#$name")
        return method.invoke(instance, *args)
    }

    fun callStaticMethod(clazz: Class<*>, name: String, vararg args: Any?): Any? {
        val method = bestMatch(clazz, name, args, static = true)
            ?: throw NoSuchMethodException("${clazz.name}#$name")
        return method.invoke(null, *args)
    }

    fun getObjectField(instance: Any, name: String): Any? {
        val type = instance.javaClass
        recallLastField(type, name)?.let { return it.get(instance) }
        val byName = inheritedFieldCache.get(type)
        byName[name]?.let {
            rememberLastField(type, name, it)
            return it.get(instance)
        }
        var current: Class<*>? = type
        while (current != null) {
            val field = runCatching { current.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                field.isAccessible = true
                val cached = byName.putIfAbsent(name, field) ?: field
                rememberLastField(type, name, cached)
                return cached.get(instance)
            }
            current = current.superclass
        }
        throw NoSuchFieldException("${instance.javaClass.name}#$name")
    }

    fun setObjectField(instance: Any, name: String, value: Any?) {
        instanceField(instance.javaClass, name).set(instance, value)
    }

    private fun instanceField(type: Class<*>, name: String): Field {
        recallLastField(type, name)?.let { return it }
        val byName = inheritedFieldCache.get(type)
        byName[name]?.let {
            rememberLastField(type, name, it)
            return it
        }
        var current: Class<*>? = type
        while (current != null) {
            val field = runCatching { current.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                field.isAccessible = true
                val cached = byName.putIfAbsent(name, field) ?: field
                rememberLastField(type, name, cached)
                return cached
            }
            current = current.superclass
        }
        throw NoSuchFieldException("${type.name}#$name")
    }

    fun getStaticObjectField(clazz: Class<*>, name: String): Any? =
        findField(clazz, name).get(null)

    fun setStaticObjectField(clazz: Class<*>, name: String, value: Any?) {
        findField(clazz, name).set(null, value)
    }

    fun newInstance(clazz: Class<*>, vararg args: Any?): Any {
        val argc = args.size
        val byArity = constructorCache.get(clazz)
        val candidates = byArity[argc] ?: clazz.declaredConstructors
            .filter { it.parameterTypes.size == argc }
            .onEach { it.isAccessible = true }
            .toList()
            .also { byArity.putIfAbsent(argc, it) }
        val constructor = candidates.firstOrNull { matches(it.parameterTypes, args) }
            ?: throw NoSuchMethodException("${clazz.name}(${args.joinToString { it?.javaClass?.simpleName ?: "null" }})")
        return constructor.newInstance(*args)
    }

    private fun bestMatch(
        clazz: Class<*>,
        name: String,
        args: Array<out Any?>,
        static: Boolean,
    ): Method? {
        val argc = args.size
        val useFast = argc <= 3
        val arg0 = args.getOrNull(0)?.javaClass ?: NULL_TYPE
        val arg1 = args.getOrNull(1)?.javaClass ?: NULL_TYPE
        val arg2 = args.getOrNull(2)?.javaClass ?: NULL_TYPE
        if (useFast) {
            recallLastMethod(clazz, name, static, argc, arg0, arg1, arg2)?.let { return it }
        }
        val key = MethodLookupKey(name, static, argc)
        val byKey = methodCache.get(clazz)
        val candidates = byKey[key] ?: buildList {
            var current: Class<*>? = clazz
            while (current != null) {
                current.declaredMethods.forEach {
                    if (it.name == name && Modifier.isStatic(it.modifiers) == static &&
                        it.parameterTypes.size == argc
                    ) {
                        it.isAccessible = true
                        add(it)
                    }
                }
                current = current.superclass
            }
        }.also { byKey.putIfAbsent(key, it) }

        val method = candidates.firstOrNull { matches(it.parameterTypes, args) } ?: return null
        if (useFast) rememberLastMethod(clazz, name, static, argc, arg0, arg1, arg2, method)
        return method
    }

    private fun recallLastMethod(
        clazz: Class<*>,
        name: String,
        static: Boolean,
        argc: Int,
        arg0: Class<*>,
        arg1: Class<*>,
        arg2: Class<*>,
    ): Method? {
        val slots = lastMethod.get() ?: return null
        if (weakValue(slots[FAST_METHOD_CLASS]) !== clazz) return null
        if (slots[FAST_METHOD_NAME] != name) return null
        if (slots[FAST_METHOD_STATIC] != static) return null
        if (slots[FAST_METHOD_ARGC] != argc) return null
        if (weakValue(slots[FAST_METHOD_ARG0]) !== arg0) return null
        if (weakValue(slots[FAST_METHOD_ARG1]) !== arg1) return null
        if (weakValue(slots[FAST_METHOD_ARG2]) !== arg2) return null
        return weakValue(slots[FAST_METHOD_TARGET]) as? Method
    }

    private fun rememberLastMethod(
        clazz: Class<*>,
        name: String,
        static: Boolean,
        argc: Int,
        arg0: Class<*>,
        arg1: Class<*>,
        arg2: Class<*>,
        method: Method,
    ) {
        val slots = lastMethod.get() ?: return
        putWeak(slots, FAST_METHOD_CLASS, clazz)
        slots[FAST_METHOD_NAME] = name
        slots[FAST_METHOD_STATIC] = static
        slots[FAST_METHOD_ARGC] = argc
        putWeak(slots, FAST_METHOD_ARG0, arg0)
        putWeak(slots, FAST_METHOD_ARG1, arg1)
        putWeak(slots, FAST_METHOD_ARG2, arg2)
        putWeak(slots, FAST_METHOD_TARGET, method)
    }

    private fun recallLastField(clazz: Class<*>, name: String): Field? {
        val slots = lastField.get() ?: return null
        for (index in 0 until FAST_FIELD_ENTRIES) {
            val base = index * FAST_FIELD_STRIDE
            val field = weakValue(slots[base + 2]) as? Field ?: continue
            if (weakValue(slots[base]) === clazz && slots[base + 1] == name) return field
        }
        return null
    }

    private fun rememberLastField(clazz: Class<*>, name: String, field: Field) {
        val slots = lastField.get() ?: return
        val next = (slots[FAST_FIELD_NEXT] as? Int ?: 0) and (FAST_FIELD_ENTRIES - 1)
        val base = next * FAST_FIELD_STRIDE
        slots[FAST_FIELD_NEXT] = (next + 1) and (FAST_FIELD_ENTRIES - 1)
        putWeak(slots, base, clazz)
        slots[base + 1] = name
        putWeak(slots, base + 2, field)
    }

    private fun weakValue(value: Any?): Any? = (value as? WeakReference<*>)?.get()

    private fun putWeak(slots: Array<Any?>, index: Int, value: Any) {
        val existing = slots[index] as? WeakReference<*>
        if (existing?.get() === value) return
        slots[index] = WeakReference(value)
    }

    private fun matches(parameterTypes: Array<Class<*>>, args: Array<out Any?>): Boolean {
        if (parameterTypes.size != args.size) return false
        return parameterTypes.indices.all { i ->
            val arg = args[i]
            arg == null || boxed(parameterTypes[i]).isInstance(arg)
        }
    }

    private fun boxed(type: Class<*>): Class<*> = when (type) {
        java.lang.Boolean.TYPE -> java.lang.Boolean::class.java
        java.lang.Byte.TYPE -> java.lang.Byte::class.java
        java.lang.Character.TYPE -> java.lang.Character::class.java
        java.lang.Short.TYPE -> java.lang.Short::class.java
        java.lang.Integer.TYPE -> java.lang.Integer::class.java
        java.lang.Long.TYPE -> java.lang.Long::class.java
        java.lang.Float.TYPE -> java.lang.Float::class.java
        java.lang.Double.TYPE -> java.lang.Double::class.java
        else -> type
    }

    /** 供线程热路径缓存使用的 null 参数占位类型；避免引用插件类。 */
    private val NULL_TYPE: Class<*> = java.lang.Void.TYPE
}

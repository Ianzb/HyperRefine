package cn.ianzb.hyperrefine.hook.assistant

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 负一屏小部件数量限制解除。
 *
 * 负一屏用 `LimitResult` 汇总独立小部件、非独立小部件、MAML 与总量四类计数上限；
 * 其中无参布尔方法（当前版本混淆为 `p9.h.a()`）返回「总量已达硬上限」，
 * 添加校验、详情页、栈编辑与卡片加载都会先查询该判定。
 * 开关开启时把该判定短路为 `false`（未达上限），关闭时保持原逻辑。
 *
 * 目标方法通过 DexKit 锚定：
 * - 声明类使用字符串 `LimitResult(isSuccessful=`；
 * - 方法内使用整数常量 `2`（硬上限标记）、返回 `boolean` 且无参数。
 * 解析失败或结构校验不通过时抛出异常、不安装回调（fail-closed）。
 *
 * 目标进程：`com.miui.personalassistant`。
 */
class AssistantWidgetLimitHook : BaseHook() {

    override val key: String = AssistantWidgetKeys.UNLOCK_WIDGET_LIMIT

    override fun useDexKit(): Boolean = true

    private var limitReachedMethod: Method? = null

    private val bypassLogged = AtomicBoolean(false)

    override fun initDexKit(): Boolean {
        val method = requiredMember<Method>("widget_count_limit_reached") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass {
                        usingStrings(LIMIT_RESULT_MARKER)
                    }
                    usingNumbers(HARD_LIMIT_TYPE)
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }.singleOrNull()
                ?: throw IllegalStateException("$tag: widget count limit predicate not found")
        }
        verifyLimitMethod(method)
        limitReachedMethod = method
        HookHelper.log("$tag: resolved ${method.declaringClass.name}.${method.name}()Z")
        return true
    }

    override fun init() {
        val method = limitReachedMethod ?: return
        HookHelper.hookBefore(method) { param ->
            try {
                val result = bypassResult(HookPrefs.getBoolean(key, false))
                if (result != null) {
                    param.setResultValue(result)
                    if (bypassLogged.compareAndSet(false, true)) {
                        HookHelper.log("$tag: widget count limit bypassed")
                    }
                }
            } catch (t: Throwable) {
                HookHelper.log("$tag: widget count limit bypass failed", t)
            }
        }
    }

    companion object {
        internal const val LIMIT_RESULT_MARKER = "LimitResult(isSuccessful="
        internal const val HARD_LIMIT_TYPE = 2
        private const val MIN_LIMIT_UNIT_FIELDS = 4
        private const val MIN_LIMIT_UNIT_INTS = 4

        /** 开关开启时把「已达上限」短路为 false（允许继续添加）；关闭时返回 null 表示不干预。 */
        internal fun bypassResult(enabled: Boolean): Boolean? = if (enabled) false else null

        internal fun verifyLimitMethod(method: Method) {
            require(method.returnType == Boolean::class.javaPrimitiveType) {
                "unexpected return type ${method.returnType.name}"
            }
            require(method.parameterCount == 0) {
                "unexpected parameter count ${method.parameterCount}"
            }
            require(Modifier.isPublic(method.modifiers) && !Modifier.isStatic(method.modifiers)) {
                "unexpected modifiers 0x${Integer.toHexString(method.modifiers)}"
            }
            require(hasLimitResultShape(method.declaringClass)) {
                "unexpected declaring class shape ${method.declaringClass.name}"
            }
        }

        internal fun hasLimitResultShape(clazz: Class<*>): Boolean {
            val hasPerPackageQuery = clazz.declaredMethods.any { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterTypes.size == 1 &&
                    method.parameterTypes[0] == String::class.java
            }
            if (!hasPerPackageQuery) return false

            val fields = clazz.declaredFields.filterNot { Modifier.isStatic(it.modifiers) }
            if (fields.none { Set::class.java.isAssignableFrom(it.type) }) return false

            val unitType = fields
                .map { it.type }
                .filter { type ->
                    !type.isPrimitive &&
                        type != String::class.java &&
                        !Set::class.java.isAssignableFrom(type)
                }
                .groupingBy { it }
                .eachCount()
                .entries
                .firstOrNull { it.value >= MIN_LIMIT_UNIT_FIELDS }
                ?.key
                ?: return false

            val unitInts = unitType.declaredFields.count { field ->
                !Modifier.isStatic(field.modifiers) && field.type == Int::class.javaPrimitiveType
            }
            return unitInts >= MIN_LIMIT_UNIT_INTS
        }
    }
}

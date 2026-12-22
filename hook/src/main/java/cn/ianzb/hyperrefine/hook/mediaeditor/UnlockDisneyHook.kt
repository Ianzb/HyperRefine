package cn.ianzb.hyperrefine.hook.mediaeditor

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 解锁迪士尼角色玩法：分别放行米奇（mickey）、草莓熊（lotso / bear）与公主（princess）判定。
 *
 * DexKit 锚点：
 * - mickey：无参调用方使用 `magic_recycler_matting_0` / `magic_recycler_clear_icon`，
 *   目标方法为静态、无参、返回 `boolean`；
 * - lotso：与 mickey 同一声明类内最后一个静态无参 `boolean` 方法；
 * - princess：同一声明类内最后一个静态 `final` 字段，其类型上返回 `Object` 的单参方法。
 *
 * 当前版本（2.12）特征串所在类已改为列表构建器，上述静态判定锚点不存在，安装会失败并
 * 保持宿主原行为（fail-closed）；仅在主开关与角色子开关同时开启时放行。
 */
class UnlockDisneyHook : BaseHook() {

    override val key: String = MediaEditorKeys.UNLOCK_DISNEY

    override val keys: List<String> = listOf(
        MediaEditorKeys.UNLOCK_DISNEY,
        MediaEditorKeys.DISNEY_MICKEY,
        MediaEditorKeys.DISNEY_LOTSO,
        MediaEditorKeys.DISNEY_PRINCESS,
    )

    override fun useDexKit(): Boolean = true

    private var mickeyGate: Method? = null
    private var lotsoGate: Method? = null
    private var princessGate: Method? = null

    override fun initDexKit(): Boolean {
        val mickey = requiredMember<Method>("disney_mickey_gate") { bridge ->
            bridge.findMethod {
                matcher {
                    addCaller(
                        MethodMatcher()
                            .usingStrings(MATTING_MARKER, CLEAR_ICON_MARKER)
                            .paramCount(0)
                    )
                    modifiers(Modifier.STATIC)
                    returnType(Boolean::class.javaPrimitiveType!!)
                    paramCount(0)
                }
            }.singleOrNull()
                ?: throw NoSuchMethodException("$tag: Disney mickey gate not found")
        }
        check(
            Modifier.isStatic(mickey.modifiers) &&
                mickey.returnType == Boolean::class.javaPrimitiveType &&
                mickey.parameterCount == 0
        ) { "$tag: unexpected Disney mickey gate signature" }

        val declaring = mickey.declaringClass
        val lotso = declaring.declaredMethods
            .filter { method ->
                method != mickey &&
                    !method.isSynthetic &&
                    Modifier.isStatic(method.modifiers) &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount == 0
            }
            .lastOrNull()
            ?: throw NoSuchMethodException("$tag: Disney bear gate not found")

        val princessField = declaring.declaredFields
            .filter { field ->
                !field.isSynthetic &&
                    Modifier.isStatic(field.modifiers) &&
                    Modifier.isFinal(field.modifiers)
            }
            .lastOrNull()
            ?: throw NoSuchFieldException("$tag: Disney princess field not found")
        val princess = princessField.type.declaredMethods
            .filter { method ->
                !method.isSynthetic &&
                    !Modifier.isStatic(method.modifiers) &&
                    method.returnType == Any::class.java &&
                    method.parameterCount == 1
            }
            .singleOrNull()
            ?: throw NoSuchMethodException("$tag: Disney princess gate not found")

        mickeyGate = mickey
        lotsoGate = lotso
        princessGate = princess
        return true
    }

    override fun init() {
        hookGate(
            checkNotNull(mickeyGate) { "$tag: Disney mickey gate not resolved" },
            MediaEditorKeys.DISNEY_MICKEY,
        )
        hookGate(
            checkNotNull(lotsoGate) { "$tag: Disney bear gate not resolved" },
            MediaEditorKeys.DISNEY_LOTSO,
        )
        hookGate(
            checkNotNull(princessGate) { "$tag: Disney princess gate not resolved" },
            MediaEditorKeys.DISNEY_PRINCESS,
        )
    }

    private fun hookGate(method: Method, subKey: String) {
        HookHelper.hookBefore(method) { param ->
            try {
                val active = MediaEditorPolicy.isSubSwitchActive(
                    HookPrefs.getBoolean(MediaEditorKeys.UNLOCK_DISNEY, false),
                    HookPrefs.getBoolean(subKey, false),
                )
                if (active) param.setResultValue(true)
            } catch (t: Throwable) {
                HookHelper.log("$tag: ${method.name} override failed", t)
            }
        }
    }

    private companion object {
        const val MATTING_MARKER = "magic_recycler_matting_0"
        const val CLEAR_ICON_MARKER = "magic_recycler_clear_icon"
    }
}

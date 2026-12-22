package cn.ianzb.hyperrefine.hook.mediaeditor

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import org.luckypray.dexkit.query.enums.UsingType
import org.luckypray.dexkit.query.matchers.FieldMatcher
import org.luckypray.dexkit.query.matchers.MethodMatcher
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 解锁定制画框：按机型品牌（Leica / POCO / Redmi / 其他）分别放行画框可用性判定。
 *
 * DexKit 锚点（2.4.0.1.2+ 结构）：被 4 参静态方法调用、该调用方调用
 * `SystemProperties.getBoolean(String, boolean)` 且方法自身使用 `List` 字段并返回 `boolean`。
 * 定位后取得声明类内所有使用 `List` 字段且返回 `boolean` 的方法，按出现顺序循环映射到
 * Leica / POCO / Redmi，单参方法映射为「其他机型」。
 *
 * 仅在主开关与对应品牌子开关同时开启时放行（返回 true），关闭时保持宿主原判定；
 * 当前版本锚点缺失时安装失败（fail-closed），不做宽泛兜底匹配。
 */
class UnlockCustomFramesHook : BaseHook() {

    override val key: String = MediaEditorKeys.UNLOCK_CUSTOM_FRAMES

    override val keys: List<String> = listOf(
        MediaEditorKeys.UNLOCK_CUSTOM_FRAMES,
        MediaEditorKeys.FRAME_LEICA,
        MediaEditorKeys.FRAME_REDMI,
        MediaEditorKeys.FRAME_POCO,
        MediaEditorKeys.FRAME_OTHER,
    )

    override fun useDexKit(): Boolean = true

    private var gates: List<FrameGate> = emptyList()

    private data class FrameGate(val method: Method, val prefKey: String)

    override fun initDexKit(): Boolean {
        val seed = requiredMember<Method>("frame_gate_seed") { bridge ->
            val matched = bridge.findMethod {
                matcher {
                    addCaller(
                        MethodMatcher()
                            .paramCount(CALLER_PARAM_COUNT)
                            .modifiers(Modifier.STATIC)
                            .addInvoke(SYSTEM_PROPERTIES_GET_BOOLEAN)
                    )
                    addUsingField(FieldMatcher().type(LIST_TYPE), UsingType.Any)
                    returnType(Boolean::class.javaPrimitiveType!!)
                }
            }
            if (matched.isEmpty()) {
                throw NoSuchMethodException("$tag: custom frame gate anchor not found")
            }
            matched.last()
        }

        val declaring = seed.declaringClass
        val gateMethods = requiredMemberList<Method>("frame_gate_methods") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass(declaring.name)
                    addUsingField(FieldMatcher().type(LIST_TYPE), UsingType.Any)
                    returnType(Boolean::class.javaPrimitiveType!!)
                }
            }
        }

        var brandIndex = 0
        gates = gateMethods.map { method ->
            check(
                method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterCount <= 1
            ) { "$tag: unexpected custom frame gate signature: ${method.name}" }
            val prefKey = if (method.parameterCount == 1) {
                MediaEditorKeys.FRAME_OTHER
            } else {
                BRAND_KEYS[brandIndex++ % BRAND_KEYS.size]
            }
            FrameGate(method, prefKey)
        }
        check(gates.isNotEmpty()) { "$tag: no custom frame gates resolved" }
        return true
    }

    override fun init() {
        gates.forEach { gate ->
            HookHelper.hookBefore(gate.method) { param ->
                try {
                    val active = MediaEditorPolicy.isSubSwitchActive(
                        HookPrefs.getBoolean(MediaEditorKeys.UNLOCK_CUSTOM_FRAMES, false),
                        HookPrefs.getBoolean(gate.prefKey, false),
                    )
                    if (active) param.setResultValue(true)
                } catch (t: Throwable) {
                    HookHelper.log("$tag: frame gate ${gate.method.name} failed", t)
                }
            }
        }
    }

    private companion object {
        const val CALLER_PARAM_COUNT = 4
        const val LIST_TYPE = "java.util.List"
        const val SYSTEM_PROPERTIES_GET_BOOLEAN =
            "Lmiuix/core/util/SystemProperties;->getBoolean(Ljava/lang/String;Z)Z"

        val BRAND_KEYS = listOf(
            MediaEditorKeys.FRAME_LEICA,
            MediaEditorKeys.FRAME_POCO,
            MediaEditorKeys.FRAME_REDMI,
        )
    }
}

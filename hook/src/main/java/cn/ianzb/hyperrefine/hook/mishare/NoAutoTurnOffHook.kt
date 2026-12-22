package cn.ianzb.hyperrefine.hook.mishare

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 禁用小米互传自动关闭。
 *
 * - 跳过延时关闭入口；
 * - 将自动关闭提示文案替换为空串，并拦截空文案 Toast；
 * - 资源 ID 按资源名惰性解析，只缓存一次。
 */
class NoAutoTurnOffHook : BaseHook() {

    override val key: String = MiShareKeys.NO_AUTO_TURN_OFF

    override fun useDexKit(): Boolean = true

    private lateinit var stopAdvertAllMethod: Method
    private lateinit var showToastMethod: Method
    private lateinit var getStringMethod: Method

    @Volatile
    private var toastIdsResolved = false

    @Volatile
    private var autoCloseToastResId = 0

    @Volatile
    private var advertAllOpenToastResId = 0

    override fun initDexKit(): Boolean {
        stopAdvertAllMethod = requiredMember<Method>("stop_advert_all") { bridge ->
            bridge.findMethod {
                matcher {
                    usingStrings("stopAdvertAllDelay")
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: stopAdvertAllDelay method not found")
        }
        check(
            stopAdvertAllMethod.returnType == Void.TYPE &&
                stopAdvertAllMethod.parameterCount == 0
        ) {
            "$tag: unexpected stopAdvertAllDelay signature"
        }

        showToastMethod = requiredMember<Method>("show_toast") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass {
                        fieldCount(0)
                        methodCount(2)
                    }
                    returnType("void")
                    paramTypes("android.content.Context", "java.lang.CharSequence", "int")
                    modifiers(Modifier.STATIC)
                }
            }.singleOrNull() ?: throw IllegalStateException("$tag: showToast method not found")
        }
        check(
            Modifier.isStatic(showToastMethod.modifiers) &&
                showToastMethod.returnType == Void.TYPE &&
                showToastMethod.parameterTypes.contentEquals(
                    arrayOf<Class<*>>(
                        Context::class.java,
                        CharSequence::class.java,
                        Int::class.javaPrimitiveType!!,
                    )
                )
        ) {
            "$tag: unexpected showToast signature"
        }

        getStringMethod = Reflect.findMethod(
            Context::class.java,
            "getString",
            Int::class.javaPrimitiveType!!,
        )
        check(
            !Modifier.isStatic(getStringMethod.modifiers) &&
                getStringMethod.returnType == String::class.java
        ) {
            "$tag: unexpected Context.getString signature"
        }
        return true
    }

    override fun init() {
        HookHelper.hookBefore(stopAdvertAllMethod) { param ->
            runCatching { param.setResultValue(null) }
                .onFailure { HookHelper.log("$tag: skip stopAdvertAllDelay failed", it) }
        }

        HookHelper.hookBefore(getStringMethod) { param ->
            runCatching {
                val context = param.thisObject as? Context ?: return@runCatching
                if (context.packageName != MiShareKeys.TARGET_PACKAGE) return@runCatching
                val resId = param.args.getOrNull(0) as? Int ?: return@runCatching
                if (resId == 0) return@runCatching
                ensureToastIds(context)
                val autoCloseId = autoCloseToastResId
                val advertAllOpenId = advertAllOpenToastResId
                if (
                    (autoCloseId != 0 && resId == autoCloseId) ||
                    (advertAllOpenId != 0 && resId == advertAllOpenId)
                ) {
                    param.setResultValue("")
                }
            }.onFailure { HookHelper.log("$tag: suppress auto-turn-off toast text failed", it) }
        }

        HookHelper.hookBefore(showToastMethod) { param ->
            runCatching {
                val text = param.args.getOrNull(1) as? CharSequence ?: return@runCatching
                if (text.isEmpty()) {
                    param.setResultValue(null)
                }
            }.onFailure { HookHelper.log("$tag: suppress empty toast failed", it) }
        }
    }

    private fun ensureToastIds(context: Context) {
        if (toastIdsResolved) return
        synchronized(this) {
            if (toastIdsResolved) return
            runCatching {
                val resources = context.resources
                autoCloseToastResId = resources.getIdentifier(
                    "toast_auto_close_in_minutes",
                    "string",
                    MiShareKeys.TARGET_PACKAGE,
                )
                advertAllOpenToastResId = resources.getIdentifier(
                    "toast_or_desc_advert_all_open",
                    "string",
                    MiShareKeys.TARGET_PACKAGE,
                )
                toastIdsResolved = true
            }.onFailure { HookHelper.log("$tag: resolve toast resource ids failed", it) }
        }
    }
}

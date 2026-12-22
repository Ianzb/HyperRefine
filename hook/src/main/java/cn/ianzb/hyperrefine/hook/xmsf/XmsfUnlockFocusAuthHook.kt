package cn.ianzb.hyperrefine.hook.xmsf

import android.os.Bundle
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * 解锁焦点通知签名白名单。
 *
 * 小米服务框架把应用认证失败封装为 `AuthError` 后交给
 * `AuthSession.a(AuthError): Bundle` 生成结果并回调调用方。开启后在该方法返回前
 * 构造标准成功结果包（`result_code=0`、`result_msg=Auth is successful`、
 * `result_auth_params` 透传原认证参数）并触发回调（非同步认证路径）。
 *
 * 7.6.30-C 中不存在旧版无参成功结果方法，改用上述单参错误分发方法作为锚点；
 * 锚点、错误码字段、参数字段或回调字段结构不符时安装失败（fail-closed）。
 */
class XmsfUnlockFocusAuthHook : BaseHook() {

    override val key: String = XmsfKeys.UNLOCK_FOCUS_AUTH_WHITELIST

    override fun useDexKit(): Boolean = true

    private var authErrorMethod: Method? = null
    private var errorCodeField: Field? = null
    private var paramsField: Field? = null
    private var callbackField: Field? = null
    private var callbackMethod: Method? = null

    override fun initDexKit(): Boolean {
        val candidates = requiredMemberList<Method>("auth_session_error_method") { bridge ->
            bridge.findMethod {
                matcher {
                    declaredClass(AUTH_SESSION_CLASS)
                    modifiers = Modifier.FINAL
                    paramCount = 1
                    returnType = "android.os.Bundle"
                }
            }
        }
        val method = candidates.singleOrNull { candidate ->
            candidate.parameterTypes.singleOrNull()?.name == AUTH_ERROR_CLASS
        } ?: throw IllegalStateException("$tag: AuthSession AuthError method not found")

        check(
            !Modifier.isStatic(method.modifiers) &&
                !Modifier.isAbstract(method.modifiers) &&
                method.returnType == Bundle::class.java
        ) { "$tag: unexpected AuthSession error method signature" }

        val sessionClass = method.declaringClass
        val errorClass = method.parameterTypes[0]
        val codeField = errorClass.declaredFields.singleOrNull { field ->
            !Modifier.isStatic(field.modifiers) && field.type == Int::class.javaPrimitiveType
        } ?: throw IllegalStateException("$tag: AuthError int field not found")

        val params = sessionClass.declaredFields.singleOrNull { field ->
            !Modifier.isStatic(field.modifiers) && field.type == Bundle::class.java
        } ?: throw IllegalStateException("$tag: AuthSession params field not found")

        val callback = sessionClass.declaredFields.singleOrNull { field ->
            !Modifier.isStatic(field.modifiers) && field.type.name == CALLBACK_CLASS
        } ?: throw IllegalStateException("$tag: AuthSession callback field not found")

        val onResult = callback.type.getMethod(CALLBACK_METHOD, Bundle::class.java)
        check(Modifier.isPublic(onResult.modifiers)) { "$tag: unexpected callback method visibility" }

        codeField.isAccessible = true
        params.isAccessible = true
        callback.isAccessible = true
        onResult.isAccessible = true
        method.isAccessible = true

        authErrorMethod = method
        errorCodeField = codeField
        paramsField = params
        callbackField = callback
        callbackMethod = onResult
        return true
    }

    override fun init() {
        val method = checkNotNull(authErrorMethod) { "$tag: AuthSession error method not resolved" }
        val codeField = checkNotNull(errorCodeField) { "$tag: AuthError field not resolved" }
        val params = checkNotNull(paramsField) { "$tag: AuthSession params field not resolved" }
        val callback = checkNotNull(callbackField) { "$tag: AuthSession callback field not resolved" }
        val onResult = checkNotNull(callbackMethod) { "$tag: callback method not resolved" }

        HookHelper.hookBefore(method) { param ->
            try {
                val error = param.args.getOrNull(0) ?: return@hookBefore
                if (!XmsfAuthPolicy.shouldIntercept(
                        HookPrefs.getBoolean(key, false),
                        hasError = true,
                    )
                ) {
                    return@hookBefore
                }
                val session = param.thisObject ?: return@hookBefore
                val errorCode = runCatching { codeField.getInt(error) }.getOrDefault(-1)
                val result = Bundle().apply {
                    putInt(XmsfAuthPolicy.RESULT_CODE, XmsfAuthPolicy.SUCCESS_CODE)
                    putString(XmsfAuthPolicy.RESULT_MSG, XmsfAuthPolicy.SUCCESS_MESSAGE)
                    putBundle(XmsfAuthPolicy.RESULT_PARAMS, params.get(session) as? Bundle)
                }
                val cb = callback.get(session)
                if (cb != null) onResult.invoke(cb, result)
                param.setResultValue(result)
                HookHelper.log("$tag: replaced auth error code=$errorCode with success result")
            } catch (t: Throwable) {
                HookHelper.log("$tag: replace auth error failed", t)
            }
        }
    }

    private companion object {
        const val AUTH_SESSION_CLASS = "com.xiaomi.xms.auth.AuthSession"
        const val AUTH_ERROR_CLASS = "com.xiaomi.xms.auth.AuthError"
        const val CALLBACK_CLASS = "com.xiaomi.xms.auth.IAuthServiceCallback"
        const val CALLBACK_METHOD = "onAuthResult"
    }
}

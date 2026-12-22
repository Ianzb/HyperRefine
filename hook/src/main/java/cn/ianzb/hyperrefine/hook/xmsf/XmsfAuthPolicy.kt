package cn.ianzb.hyperrefine.hook.xmsf

/**
 * 小米服务框架认证结果改写策略。
 *
 * 仅保留宿主成功结果包使用的字段名与内容，供 Hook 与单测共用。
 */
internal object XmsfAuthPolicy {

    const val RESULT_CODE = "result_code"
    const val RESULT_MSG = "result_msg"
    const val RESULT_PARAMS = "result_auth_params"
    const val SUCCESS_CODE = 0
    const val SUCCESS_MESSAGE = "Auth is successful"

    fun shouldIntercept(enabled: Boolean, hasError: Boolean): Boolean = enabled && hasError
}

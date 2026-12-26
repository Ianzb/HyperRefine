package cn.ianzb.hyperrefine.hook.home

/** 长按菜单分享请求的识别与目标包名校验（无 Android 依赖，便于单测）。 */
object HomeSharePolicy {

    const val ACTION_SEND = "android.intent.action.SEND"
    const val PACKAGE_NAME_EXTRA = "android.intent.extra.PACKAGE_NAME"
    const val MISHARE_PACKAGE_NAME_EXTRA = "com.miui.mishare.extra.MISHARE_APK_PACKAGE_NAME"

    private val packageNameRegex = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$")

    fun isValidPackageName(value: String?): Boolean =
        value != null && value.length <= 255 && packageNameRegex.matches(value)

    /**
     * 校验模块分享 Activity 收到的显式请求：
     * 支持原生重定向后的官方 SEND APK Intent 与模块自定义 action，二者都必须携带合法目标
     * 包名，且不得带 data / clipData / stream；米分享包名扩展存在时必须与目标包名一致。
     */
    fun matchShareActivityRequest(
        action: String?,
        mimeType: String?,
        hasData: Boolean,
        hasClipData: Boolean,
        hasStreamExtra: Boolean,
        packageExtra: String?,
        mishareExtra: String?,
    ): String? {
        if (hasData || hasClipData || hasStreamExtra) return null
        if (!isValidPackageName(packageExtra)) return null
        if (mishareExtra != null && mishareExtra != packageExtra) return null
        return when (action) {
            HomeShareContract.ACTION_SHARE_APP -> packageExtra
            ACTION_SEND -> packageExtra.takeIf { mimeType == HomeShareContract.APK_MIME_TYPE }
            else -> null
        }
    }
}

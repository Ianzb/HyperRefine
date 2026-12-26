package cn.ianzb.hyperrefine.hook.home

/** 桌面「分享应用」与模块分享组件之间的固定契约。 */
object HomeShareContract {

    const val MODULE_PACKAGE = "cn.ianzb.hyperrefine"
    const val SHARE_ACTIVITY_CLASS = "cn.ianzb.hyperrefine.share.ShareApkActivity"
    const val PROVIDER_AUTHORITY = "cn.ianzb.hyperrefine.shareapk"
    const val ACTION_SHARE_APP = "cn.ianzb.hyperrefine.action.SHARE_APP_APK"
    const val EXTRA_PACKAGE_NAME = "cn.ianzb.hyperrefine.extra.PACKAGE_NAME"
    const val URI_PATH_APK = "apk"
    const val APK_MIME_TYPE = "application/vnd.android.package-archive"
}

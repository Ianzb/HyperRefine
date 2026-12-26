package cn.ianzb.hyperrefine.share

import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.os.Bundle
import android.util.Log
import android.widget.Toast
import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.home.HomeKeys
import cn.ianzb.hyperrefine.hook.home.HomeShareContract
import cn.ianzb.hyperrefine.hook.home.HomeSharePolicy

/**
 * 分享应用入口：校验桌面来源与目标包名后，仅对已安装应用的基础 APK 生成
 * 只读 content URI，并通过系统分享面板临时授予读取权限。
 */
class ShareApkActivity : Activity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        try {
            handleShare()
        } catch (t: Throwable) {
            Log.w(TAG, "share app failed", t)
            toast(R.string.home_share_app_unavailable)
        } finally {
            finish()
        }
    }

    private fun handleShare() {
        val from = launchedFromPackage
        if (!from.isNullOrEmpty() && from !in allowedCallers()) {
            Log.w(TAG, "rejected share caller")
            return
        }
        val source = intent ?: return
        val action = source.action
        val packageExtra = when (action) {
            HomeShareContract.ACTION_SHARE_APP ->
                source.getStringExtra(HomeShareContract.EXTRA_PACKAGE_NAME)
            HomeSharePolicy.ACTION_SEND ->
                source.getStringExtra(HomeSharePolicy.PACKAGE_NAME_EXTRA)
            else -> null
        }
        val mishareExtra = if (action == HomeSharePolicy.ACTION_SEND &&
            source.hasExtra(HomeSharePolicy.MISHARE_PACKAGE_NAME_EXTRA)
        ) {
            source.getStringExtra(HomeSharePolicy.MISHARE_PACKAGE_NAME_EXTRA) ?: ""
        } else {
            null
        }
        val target = HomeSharePolicy.matchShareActivityRequest(
            action = action,
            mimeType = source.type,
            hasData = source.data != null,
            hasClipData = source.clipData != null,
            hasStreamExtra = source.hasExtra(Intent.EXTRA_STREAM),
            packageExtra = packageExtra,
            mishareExtra = mishareExtra,
        ) ?: run {
            return
        }

        val file = ShareApkResolver.resolveBaseApk(this, target)
        if (file == null) {
            toast(R.string.home_share_app_missing)
            return
        }
        val apkUri = ShareApkResolver.buildUri(target)
        val share = Intent(Intent.ACTION_SEND).apply {
            type = HomeShareContract.APK_MIME_TYPE
            putExtra(Intent.EXTRA_STREAM, apkUri)
            clipData = ClipData.newUri(contentResolver, "$target.apk", apkUri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(share, getString(R.string.home_share_app_chooser_title)).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivity(chooser)
        } catch (t: Throwable) {
            Log.w(TAG, "start share chooser failed", t)
            toast(R.string.home_share_app_unavailable)
        }
    }

    private fun allowedCallers(): Set<String> =
        setOf(HomeKeys.TARGET_PACKAGE, "android", packageName)

    private fun toast(resId: Int) {
        Toast.makeText(this, resId, Toast.LENGTH_SHORT).show()
    }

    private companion object {
        const val TAG = "HyperRefineShareApk"
    }
}

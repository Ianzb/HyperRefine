package cn.ianzb.hyperrefine.share

import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import cn.ianzb.hyperrefine.hook.home.HomeShareContract
import cn.ianzb.hyperrefine.hook.home.HomeSharePolicy
import java.io.File

/** 只通过 PackageManager 解析已安装应用的基础 APK，不接受外部文件路径。 */
internal object ShareApkResolver {

    @Suppress("DEPRECATION")
    fun resolveBaseApk(context: Context, packageName: String): File? {
        if (!HomeSharePolicy.isValidPackageName(packageName)) return null
        val info = try {
            context.packageManager.getApplicationInfo(packageName, 0)
        } catch (_: Throwable) {
            return null
        }
        val sourceDir = info.sourceDir ?: return null
        if (sourceDir.isBlank()) return null
        val file = runCatching { File(sourceDir).canonicalFile }.getOrNull() ?: return null
        if (!file.name.endsWith(".apk", ignoreCase = true)) return null
        if (!file.isFile || !file.canRead() || file.length() <= 0L) return null
        return file
    }

    fun buildUri(packageName: String): Uri = Uri.Builder()
        .scheme(ContentResolver.SCHEME_CONTENT)
        .authority(HomeShareContract.PROVIDER_AUTHORITY)
        .appendPath(HomeShareContract.URI_PATH_APK)
        .appendPath(packageName)
        .build()
}

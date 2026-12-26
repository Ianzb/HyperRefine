package cn.ianzb.hyperrefine.share

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.provider.OpenableColumns
import cn.ianzb.hyperrefine.hook.home.HomeShareContract
import cn.ianzb.hyperrefine.hook.home.HomeSharePolicy
import java.io.FileNotFoundException

/**
 * 只读分享已安装应用基础 APK 的非导出 ContentProvider。
 * URI 仅携带包名，文件路径在提供方内部由 PackageManager 重新解析。
 */
class ShareApkProvider : ContentProvider() {

    override fun onCreate(): Boolean = true

    override fun getType(uri: Uri): String? =
        if (parsePackage(uri) != null) HomeShareContract.APK_MIME_TYPE else null

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        if (mode != "r") throw SecurityException("ShareApkProvider is read-only")
        val packageName = parsePackage(uri) ?: throw FileNotFoundException("invalid share uri")
        val context = context ?: throw FileNotFoundException("provider context unavailable")
        val file = ShareApkResolver.resolveBaseApk(context, packageName)
            ?: throw FileNotFoundException("apk unavailable")
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor? {
        val packageName = parsePackage(uri) ?: return null
        val context = context ?: return null
        val file = ShareApkResolver.resolveBaseApk(context, packageName) ?: return null
        val columns = projection ?: arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE)
        val cursor = MatrixCursor(columns)
        val row = Array<Any?>(columns.size) { index ->
            when (columns[index]) {
                OpenableColumns.DISPLAY_NAME -> "$packageName.apk"
                OpenableColumns.SIZE -> file.length()
                else -> null
            }
        }
        cursor.addRow(row)
        return cursor
    }

    override fun insert(uri: Uri, values: ContentValues?): Uri? =
        throw UnsupportedOperationException("read-only provider")

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int =
        throw UnsupportedOperationException("read-only provider")

    override fun update(
        uri: Uri,
        values: ContentValues?,
        selection: String?,
        selectionArgs: Array<out String>?,
    ): Int = throw UnsupportedOperationException("read-only provider")

    private fun parsePackage(uri: Uri?): String? {
        if (uri == null) return null
        if (uri.scheme != "content") return null
        if (uri.authority != HomeShareContract.PROVIDER_AUTHORITY) return null
        val segments = uri.pathSegments
        if (segments.size != 2 || segments[0] != HomeShareContract.URI_PATH_APK) return null
        val packageName = segments[1]
        return packageName.takeIf { HomeSharePolicy.isValidPackageName(it) }
    }
}

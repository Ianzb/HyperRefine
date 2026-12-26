package cn.ianzb.hyperrefine.hook.browser

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

/**
 * 解析系统默认浏览器（独立实现，思路参考 Fxxk-MiBrowser，MIT）。
 *
 * 优先取 `MATCH_DEFAULT_ONLY` 的默认处理者；若默认恰为小米浏览器则视为未设置，退回到
 * 首个非小米浏览器（`isDefault=false`，用系统选择器）。全为小米浏览器时退回第一个。
 */
object BrowserDefaultResolver {

    data class BrowserInfo(
        val packageName: String,
        val activityName: String?,
        val isDefault: Boolean,
    )

    internal fun webLaunchFlags(flags: Int): Int = flags and (
        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        ).inv()

    internal fun isWebTarget(scheme: String?, host: String?): Boolean =
        (scheme.equals("https", true) || scheme.equals("http", true)) && !host.isNullOrBlank()

    // 重新构造跨应用请求，避免原始 extras 覆盖选择器的 EXTRA_INTENT 或带出私有信息。
    internal fun redirectIntent(data: Uri, browser: BrowserInfo, flags: Int): Intent {
        val web = buildWebIntent(data, browser.packageName.takeIf { browser.isDefault })
        web.flags = webLaunchFlags(flags)
        return if (browser.isDefault) web else Intent.createChooser(web, null).apply {
            addFlags(web.flags)
        }
    }

    private fun probeIntent(): Intent =
        buildWebIntent(Uri.parse("https://www.example.com"), null)

    fun resolve(context: Context): BrowserInfo? {
        val pm = context.packageManager
        val intent = probeIntent()
        val flags = PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())

        val resolved = runCatching {
            pm.resolveActivity(intent, flags)?.activityInfo
        }.getOrNull()
        val handlers = runCatching {
            pm.queryIntentActivities(intent, flags).mapNotNull { it.activityInfo }
        }.getOrDefault(emptyList())

        // ResolverActivity 是系统选择器，只有实际网页处理者才可设为目标包。
        if (resolved != null && !XiaomiBrowserPackages.isBrowser(resolved.packageName) && handlers.any {
                it.packageName == resolved.packageName && it.name == resolved.name
            }
        ) {
            return BrowserInfo(resolved.packageName, resolved.name, true)
        }

        val fallback = handlers.firstOrNull { !XiaomiBrowserPackages.isBrowser(it.packageName) }
            ?: handlers.firstOrNull() ?: return null
        return BrowserInfo(fallback.packageName, fallback.name, false)
    }

    fun buildWebIntent(data: Uri, pkg: String?): Intent =
        Intent(Intent.ACTION_VIEW, data).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addCategory(Intent.CATEGORY_DEFAULT)
            if (pkg != null) setPackage(pkg)
        }
}

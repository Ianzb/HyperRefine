package cn.ianzb.hyperrefine.hook.browser

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri

/**
 * 解析系统默认浏览器（独立实现，思路参考 Fxxk-MiBrowser，MIT）。
 *
 * 优先取 `MATCH_DEFAULT_ONLY` 的默认处理者；Android 17 未设置默认浏览器时可能返回
 * `ResolverActivity` 占位，需忽略。若默认恰为小米浏览器或未设置默认，则返回系统选择器语义
 * （[RESOLVER_PACKAGE]、`isDefault=false`）；全为小米浏览器时退回第一个。
 */
object BrowserDefaultResolver {

    /** 系统选择器占位包名，仅用于表示“无默认浏览器、交给选择器”。 */
    const val RESOLVER_PACKAGE = "com.android.intentresolver"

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

    private fun isResolverPlaceholder(info: ActivityInfo?): Boolean {
        if (info == null) return false
        return info.packageName == RESOLVER_PACKAGE || info.name.endsWith(".ResolverActivity")
    }

    fun resolve(context: Context): BrowserInfo? {
        val pm = context.packageManager
        val intent = probeIntent()
        val defaultFlags = PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_DEFAULT_ONLY.toLong())

        val resolved = runCatching {
            pm.resolveActivity(intent, defaultFlags)?.activityInfo
        }.getOrNull()

        if (resolved != null && !isResolverPlaceholder(resolved) &&
            !XiaomiBrowserPackages.isBrowser(resolved.packageName)
        ) {
            return BrowserInfo(resolved.packageName, resolved.name, true)
        }

        val allFlags = PackageManager.ResolveInfoFlags.of(PackageManager.MATCH_ALL.toLong())
        val handlers = runCatching {
            pm.queryIntentActivities(intent, allFlags).mapNotNull { it.activityInfo }
        }.getOrDefault(emptyList())
        val candidates = handlers.filterNot { isResolverPlaceholder(it) }
        if (candidates.isEmpty()) return null

        if (candidates.any { !XiaomiBrowserPackages.isBrowser(it.packageName) }) {
            return BrowserInfo(RESOLVER_PACKAGE, null, false)
        }

        val fallback = candidates.first()
        return BrowserInfo(fallback.packageName, fallback.name, false)
    }

    fun buildWebIntent(data: Uri, pkg: String?): Intent =
        Intent(Intent.ACTION_VIEW, data).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            addCategory(Intent.CATEGORY_DEFAULT)
            if (pkg != null) setPackage(pkg)
        }
}

package cn.ianzb.hyperrefine.hook.quicksearch

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri

internal object BrowserLinks {
    val webProbe: Uri = Uri.parse("https://example.com/")

    fun webUri(uri: Uri?): Uri? = uri?.normalizeScheme()?.takeIf {
        (it.scheme == "http" || it.scheme == "https") &&
            !it.host.isNullOrBlank() && it.toString().none(Char::isWhitespace)
    }

    fun webUri(text: String?, acceptBareAddress: Boolean = false): Uri? {
        val value =
            text?.trim()?.takeIf { it.isNotEmpty() && it.none(Char::isWhitespace) } ?: return null
        webUri(Uri.parse(value))?.let { return it }
        if (!acceptBareAddress || !BrowserLinkPolicy.isBareWebAddress(value)) return null
        return webUri(Uri.parse("https://$value"))
            ?.takeUnless { BrowserLinkPolicy.isXiaomiBrowser(it.host) }
    }

    fun recoverWebUri(intent: Intent): Uri? {
        val data = intent.data
        webUri(data)?.takeUnless(::isBrowserDownload)?.let { return it }
        val scheme = data?.scheme?.lowercase()
        if (data != null && scheme != "mibrowser" && scheme != "intent" && !isBrowserDownload(data)) return null
        val serialized = data?.takeIf { scheme == "intent" }?.let {
            runCatching { Intent.parseUri(it.toString(), Intent.URI_INTENT_SCHEME) }.getOrNull()
        }
        for (key in BrowserLinkPolicy.URL_KEYS) {
            val candidates = listOf(
                data?.takeIf(Uri::isHierarchical)?.getQueryParameter(key),
                runCatching { intent.getStringExtra(key) }.getOrNull(),
                serialized?.getStringExtra(key),
            )
            candidates.firstNotNullOfOrNull {
                webUri(it, acceptBareAddress = key != "browser_fallback_url")
            }?.let { return it }
        }
        return webUri(serialized?.data)?.takeUnless(::isBrowserDownload)
    }

    fun isBrowserDownload(uri: Uri?): Boolean {
        if (uri == null || !uri.isHierarchical) return false
        return BrowserLinkPolicy.isBrowserDownload(
            uri.scheme,
            uri.host,
            uri.path,
            uri.getQueryParameter("id"),
        )
    }

    fun targetsXiaomiBrowser(intent: Intent): Boolean =
        BrowserLinkPolicy.isXiaomiBrowser(intent.component?.packageName ?: intent.getPackage()) ||
            intent.data?.scheme == "mibrowser" ||
            isBrowserDownload(intent.data)

    fun defaultPackage(context: Context): String? = runCatching {
        val activity = context.packageManager.resolveActivity(
            viewIntent(webProbe),
            PackageManager.MATCH_DEFAULT_ONLY,
        )?.activityInfo ?: return null
        activity.packageName.takeUnless {
            it == "android" || it == "com.android.intentresolver" || activity.name.endsWith(".ResolverActivity")
        }
    }.getOrNull()

    fun viewIntent(uri: Uri, packageName: String? = null): Intent =
        Intent(Intent.ACTION_VIEW, uri).apply {
            addCategory(Intent.CATEGORY_BROWSABLE)
            setPackage(packageName)
        }

    fun canOpen(context: Context, intent: Intent): Boolean = runCatching {
        context.packageManager.resolveActivity(intent, PackageManager.MATCH_DEFAULT_ONLY) != null
    }.getOrDefault(false)

    fun forDefaultBrowser(context: Context, uri: Uri, flags: Int = 0): Intent? {
        val browser = defaultPackage(context)
        val intent = viewIntent(uri, browser).setFlags(flags)
        if (canOpen(context, intent)) return intent
        return if (browser != null) viewIntent(uri).setFlags(flags).takeIf { canOpen(context, it) } else null
    }
}

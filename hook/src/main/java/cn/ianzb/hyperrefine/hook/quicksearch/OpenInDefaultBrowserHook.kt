package cn.ianzb.hyperrefine.hook.quicksearch

import android.app.Activity
import android.app.Instrumentation
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

class OpenInDefaultBrowserHook : BaseHook() {

    override val key: String = QuickSearchKeys.OPEN_IN_DEFAULT_BROWSER

    override fun init() {
        val loader = target.classLoader
        val quickSearch = Reflect.findClass("V2.p1", loader)
        val appMetaDataClass = Reflect.findClass("V2.D0", loader)

        val startFullSearch = Reflect.findMethod(
            quickSearch,
            "c",
            Context::class.java,
            Intent::class.java,
            String::class.java,
            String::class.java,
            HashMap::class.java,
        )
        check(Modifier.isStatic(startFullSearch.modifiers) && startFullSearch.returnType == Void.TYPE) {
            "$tag: unexpected startFullSearch signature"
        }

        val startActivityNoThrow = Reflect.findMethod(
            quickSearch,
            "F",
            Context::class.java,
            Intent::class.java,
        )
        check(
            Modifier.isStatic(startActivityNoThrow.modifiers) &&
                startActivityNoThrow.returnType == Boolean::class.javaPrimitiveType
        ) {
            "$tag: unexpected startActivityNoThrow signature"
        }

        val appMetaData = Reflect.findMethod(
            appMetaDataClass,
            "b",
            Context::class.java,
            String::class.java,
            String::class.java,
        )
        check(
            Modifier.isStatic(appMetaData.modifiers) &&
                appMetaData.returnType == Boolean::class.javaPrimitiveType
        ) {
            "$tag: unexpected appMetaData signature"
        }

        val execStartActivityMethods = Instrumentation::class.java.declaredMethods.filter {
            it.name == "execStartActivity" &&
                !Modifier.isStatic(it.modifiers) &&
                it.parameterTypes.size >= 2 &&
                it.parameterTypes[0] == Context::class.java
        }
        check(execStartActivityMethods.isNotEmpty()) { "$tag: Instrumentation.execStartActivity not found" }

        HookHelper.hookBefore(startFullSearch) { param ->
            val context = param.args.getOrNull(0) as? Context ?: return@hookBefore
            val intent = param.args.getOrNull(1) as? Intent ?: return@hookBefore
            val uri = searchUri(context, intent, param.args.getOrNull(2) as? String) ?: return@hookBefore
            val flags = if (context is Activity) {
                intent.flags
            } else {
                intent.flags or Intent.FLAG_ACTIVITY_NEW_TASK
            }
            val target = BrowserLinks.forDefaultBrowser(context, uri, flags) ?: return@hookBefore
            if (runCatching { context.startActivity(target) }.isSuccess) {
                param.setResultValue(null)
            }
        }

        HookHelper.hookBefore(startActivityNoThrow) { param ->
            val context = param.args.getOrNull(0) as? Context ?: return@hookBefore
            val intent = param.args.getOrNull(1) as? Intent ?: return@hookBefore
            redirect(context, intent)?.let { param.setArg(1, it) }
        }

        execStartActivityMethods.forEach { method ->
            HookHelper.hookBefore(method) { param ->
                val context = param.args.getOrNull(0) as? Context ?: return@hookBefore
                val intentIndex = param.args.indexOfFirst { it is Intent }
                if (intentIndex < 0) return@hookBefore
                val intent = param.args[intentIndex] as Intent
                redirect(context, intent)?.let { param.setArg(intentIndex, it) }
            }
        }

        HookHelper.hookBefore(appMetaData) { param ->
            if (BrowserLinkPolicy.isBrowserCapability(
                    param.args.getOrNull(1) as? String,
                    param.args.getOrNull(2) as? String,
                )
            ) {
                param.setResultValue(true)
            }
        }
    }

    private fun redirect(context: Context, intent: Intent): Intent? {
        if (!BrowserLinks.targetsXiaomiBrowser(intent)) return null
        val uri = searchUri(context, intent) ?: return null
        return BrowserLinks.forDefaultBrowser(context, uri, intent.flags)
    }

    private fun searchUri(context: Context, intent: Intent, fullSearchQuery: String? = null): Uri? {
        val data = intent.data
        if (BrowserLinks.isBrowserDownload(data)) return null
        BrowserLinks.recoverWebUri(intent)?.let { return it }
        val query = when {
            data == null -> fullSearchQuery ?: intent.getStringExtra(SearchManager.QUERY)
            data.scheme == "mibrowser" && data.host == "miui.browser.aisearch" &&
                data.path == "/open" -> data.getQueryParameter("query")

            else -> return null
        }
        BrowserLinks.webUri(query)?.takeUnless(BrowserLinks::isBrowserDownload)?.let { return it }
        return queryUri(context, query, intent.getStringExtra("urlTemp"))
    }

    private fun queryUri(context: Context, query: String?, intentTemplate: String?): Uri? {
        val keyword = query?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val encoded = Uri.encode(keyword)
        intentTemplate?.let { BrowserLinks.webUri(BrowserLinkPolicy.replaceSearchTerms(it, encoded)) }
            ?.let { return it }
        val engineTemplate = runCatching {
            val engine = Class.forName(BrowserLinkPolicy.SEARCH_ENGINE, false, context.classLoader)
                .getMethod("b", Context::class.java)
                .invoke(null, context)
            engine?.javaClass?.getMethod("h", Context::class.java)?.invoke(engine, context) as? String
        }.getOrNull()
        return engineTemplate?.let { BrowserLinks.webUri(BrowserLinkPolicy.replaceSearchTerms(it, encoded)) }
            ?: BrowserLinks.webUri(BrowserLinkPolicy.replaceSearchTerms(BrowserLinkPolicy.DEFAULT_SEARCH_URL, encoded))
    }
}

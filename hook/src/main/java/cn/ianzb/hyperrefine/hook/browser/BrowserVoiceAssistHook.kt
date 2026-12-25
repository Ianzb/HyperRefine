package cn.ianzb.hyperrefine.hook.browser

import android.content.Context
import android.content.Intent
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Method

/**
 * 小爱识屏 / 超级小爱（目标 `com.miui.voiceassist`）。
 *
 * 在识屏可用性检查时恢复网页链接，交给默认浏览器或系统选择器。
 *
 * 独立实现（思路参考 Fxxk-MiBrowser，MIT）。
 */
class BrowserVoiceAssistHook : BaseHook() {

    override val key: String = BrowserKeys.VOICE_ASSIST

    override fun init() {
        val loader = target.classLoader ?: return
        for (name in listOf("n2", "c3", "b3", "t2")) {
            val owner = Reflect.findClassIfExists("com.xiaomi.voiceassistant.utils.$name", loader) ?: continue
            hookIsIntentAvailable(owner)
            hookOpenInBrowser(owner)
        }
    }

    private fun hookIsIntentAvailable(cls: Class<*>) {
        val method = findAvailabilityMethod(cls) ?: return
        if (method.returnType != java.lang.Boolean.TYPE) return
        HookHelper.hookBefore(method) { param ->
            val intent = param.args.getOrNull(0) as? Intent ?: return@hookBefore
            val context = param.args.getOrNull(1) as? Context ?: return@hookBefore
            if (rewriteBrowserIntent(intent, context)) param.setResultValue(true)
        }
        HookHelper.log("$tag: availability check installed on ${cls.name}")
    }

    private fun hookOpenInBrowser(cls: Class<*>) {
        val method = findBrowserIntentMethod(cls) ?: return
        HookHelper.hookBefore(method) { param ->
            BrowserUrlRecovery.rememberFromValue(param.args.getOrNull(0))
        }
    }

    private fun rewriteBrowserIntent(intent: Intent, context: Context): Boolean {
        if (intent.action != Intent.ACTION_VIEW) return false
        val targetsBrowser = XiaomiBrowserPackages.isBrowser(intent.`package`) ||
            XiaomiBrowserPackages.isBrowser(intent.component?.packageName)
        if (!targetsBrowser) return false

        val recovered = BrowserUrlRecovery.recoverForRedirect(intent) ?: return false
        if ((!recovered.scheme.equals("https", ignoreCase = true) &&
                !recovered.scheme.equals("http", ignoreCase = true)) || recovered.host.isNullOrBlank()
        ) return false
        val browser = BrowserDefaultResolver.resolve(context) ?: return false
        val web = Intent(intent).apply {
            data = recovered
            component = null
            selector = null
            setPackage(browser.packageName.takeIf { browser.isDefault })
            addCategory(Intent.CATEGORY_BROWSABLE)
            addCategory(Intent.CATEGORY_DEFAULT)
        }
        val replacement = if (browser.isDefault) web else Intent.createChooser(web, null)
        intent.action = replacement.action
        intent.setDataAndType(replacement.data, replacement.type)
        intent.component = null
        intent.selector = null
        intent.setPackage(replacement.`package`)
        intent.categories?.toList()?.forEach(intent::removeCategory)
        replacement.categories?.forEach(intent::addCategory)
        intent.replaceExtras(replacement)
        // 选择器自身需要启动标志，网页 Intent 仍保留原始标志和附加数据。
        intent.flags = replacement.flags or web.flags
        return true
    }

    companion object {
        /** 8.4.30 的 `IntentUtils.q(Intent, Context)` 承接旧版可用性检查。 */
        fun findAvailabilityMethod(cls: Class<*>): Method? =
            Reflect.findMethodIfExists(cls, "isIntentAvailable", Intent::class.java, Context::class.java)
                ?: cls.declaredMethods.firstOrNull {
                    it.returnType == java.lang.Boolean.TYPE &&
                        it.parameterTypes.contentEquals(arrayOf(Intent::class.java, Context::class.java))
                }

        /** 8.4.30 的 `IntentUtils.y(String)` 承接旧版 `openInBrowser(String)`。 */
        fun findBrowserIntentMethod(cls: Class<*>): Method? =
            Reflect.findMethodIfExists(cls, "openInBrowser", String::class.java)
                ?: Reflect.findMethodIfExists(cls, "y", String::class.java)
                    ?.takeIf { it.returnType == Intent::class.java }
    }
}

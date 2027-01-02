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
        val targetPackage = intent.`package`
        val targetComponentPackage = intent.component?.packageName
        val xiaomiTarget = XiaomiBrowserPackages.isBrowser(targetPackage) ||
            XiaomiBrowserPackages.isBrowser(targetComponentPackage)
        val miWeb = BrowserUrlRecovery.isMiBrowserWebIntent(intent)
        if (!xiaomiTarget && !miWeb) return false

        val defaultPackage = BrowserDefaultResolver.resolve(context)
            ?.takeIf { it.isDefault }?.packageName
        val defaultTarget = miWeb && defaultPackage != null &&
            (targetPackage == defaultPackage || targetComponentPackage == defaultPackage)
        if (!xiaomiTarget && !defaultTarget) return false

        // 目标是默认浏览器但 URI 仍是 mibrowser 时，只从当前 URI 取地址，避免串用历史缓存。
        val recovered = if (defaultTarget) {
            BrowserUrlRecovery.recoverFromMiScheme(intent)
        } else {
            BrowserUrlRecovery.recoverForRedirect(intent)
        } ?: return false
        if (!BrowserDefaultResolver.isWebTarget(recovered.scheme, recovered.host)) return false

        val browser = BrowserDefaultResolver.resolve(context) ?: return false
        val replacement = BrowserDefaultResolver.redirectIntent(recovered, browser, intent.flags)
        intent.action = replacement.action
        intent.setDataAndType(replacement.data, replacement.type)
        intent.component = null
        intent.selector = null
        intent.setPackage(replacement.`package`)
        intent.categories?.toList()?.forEach(intent::removeCategory)
        replacement.categories?.forEach(intent::addCategory)
        intent.replaceExtras(replacement)
        intent.clipData = null
        intent.identifier = null
        intent.flags = replacement.flags
        return true
    }

    companion object {
        /** 8.4.30 的 `IntentUtils.q(Intent, Context)` 承接旧版可用性检查。 */
        fun findAvailabilityMethod(cls: Class<*>): Method? =
            Reflect.findMethodIfExists(cls, "isIntentAvailable", Intent::class.java, Context::class.java)
                ?.takeIf { it.returnType == java.lang.Boolean.TYPE }
                ?: cls.declaredMethods.singleOrNull {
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

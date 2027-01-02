package cn.ianzb.hyperrefine.hook.browser

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.util.Collections
import java.util.WeakHashMap

/**
 * 小米识屏 / 小爱 / AI 引擎的 URL 来源缓存（独立实现，思路参考 Fxxk-MiBrowser，MIT）。
 *
 * 系统组件会先接收识别到的网页文本，再把跳转改写成浏览器下载页；在入口方法参数中提前
 * 缓存网页地址，供后续恢复使用。仅对少量候选类挂载，并限制总挂载数量。
 */
object BrowserUrlSourceHooks {

    private const val MAX_HOOKS = 80

    private val URL_SOURCE_CLASS_CANDIDATES = listOf(
        // Xiaomi AI Engine / screen recognition / clipboard recognition
        "com.xiaomi.aicr.copydirect.util.SmartPasswordUtils",
        "com.xiaomi.aicr.copydirect.CopyDirectActivity",
        "com.xiaomi.aicr.copydirect.CopyDirectService",
        "com.xiaomi.aicr.screen.ScreenRecognitionActivity",
        "com.xiaomi.aicr.screen.ScreenRecognitionService",
        "com.xiaomi.aicr.smartaction.SmartActionActivity",
        "com.xiaomi.aicr.smartaction.SmartActionService",
        // Xiaomi AI vision assistant
        "com.xiaomi.aiasst.vision.ScreenRecognitionActivity",
        "com.xiaomi.aiasst.vision.ScreenRecognitionService",
        "com.xiaomi.aiasst.vision.SmartActionHandler",
        "com.xiaomi.aiasst.vision.VisionRecognitionManager",
        // XiaoAi / Super XiaoAi utility and screen-understanding layers
        "com.miui.voiceassist.ui.ScreenRecognitionActivity",
        "com.miui.voiceassist.service.ScreenRecognitionService",
        "com.xiaomi.voiceassistant.screenrecognition.ScreenRecognitionActivity",
        "com.xiaomi.voiceassistant.screenrecognition.ScreenRecognitionPresenter",
        "com.xiaomi.voiceassistant.screenrecognition.ScreenRecognitionService",
        "com.xiaomi.voiceassistant.utils.t2",
        "com.xiaomi.voiceassistant.smartaction.SmartActionHandler",
        "com.xiaomi.voiceassistant.screen.ScreenRecognitionManager",
        // Obfuscated candidates observed on some HyperOS builds
        "i26",
    )

    private val installed = Collections.synchronizedMap(WeakHashMap<ClassLoader, String>())

    fun install(loader: ClassLoader, packageName: String) {
        if (installed[loader] == packageName) return
        installed[loader] = packageName
        var hookedCount = 0
        for (className in URL_SOURCE_CLASS_CANDIDATES) {
            if (hookedCount >= MAX_HOOKS) break
            val clazz = Reflect.findClassIfExists(className, loader) ?: continue
            for (method in clazz.declaredMethods) {
                if (hookedCount >= MAX_HOOKS) break
                if (method.parameterTypes.none(::isCarrierType)) continue
                val ok = runCatching {
                    HookHelper.hookBefore(method) { param ->
                        for (arg in param.args) {
                            if (arg is Intent || arg is String || arg is Uri || arg is Bundle ||
                                arg is CharSequence
                            ) {
                                BrowserUrlRecovery.rememberFromValue(arg)
                            }
                        }
                    }
                    true
                }.getOrDefault(false)
                if (!ok) continue
                hookedCount++
            }
        }
        HookHelper.log("BrowserUrlSourceHooks: hooked $hookedCount methods for $packageName")
    }

    private fun isCarrierType(type: Class<*>): Boolean =
        type == Intent::class.java ||
            type == String::class.java ||
            type == Uri::class.java ||
            type == Bundle::class.java ||
            CharSequence::class.java.isAssignableFrom(type)
}

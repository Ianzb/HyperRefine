package cn.ianzb.hyperrefine.hook.mms

import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.PersistableBundle
import android.os.SystemClock
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.lang.reflect.Modifier

/**
 * 验证码短信对应的 PendingIntent 创建后，把识别出的验证码写入剪贴板。
 *
 * 仅写入验证码本身，不写整条短信；解析失败或无法确定唯一验证码时保持原行为。
 * 同一验证码在短时间内重复触发时只写一次，日志不输出验证码内容。
 */
class AutoCopyVerificationCodeHook : BaseHook() {

    override val key: String = MmsKeys.AUTO_COPY_VERIFICATION_CODE

    private val copyLock = Any()
    private var lastCode: String? = null
    private var lastAtMillis: Long = 0L

    override fun init() {
        val resolved = VerificationCodeFactoryPolicy.resolveFactories { spec ->
            val method = Reflect.findMethodIfExists(
                PendingIntent::class.java,
                spec.name,
                *parameterTypes(spec.withBundle),
            ) ?: return@resolveFactories null
            check(
                Modifier.isStatic(method.modifiers) &&
                    method.returnType == PendingIntent::class.java
            ) { "$tag: unexpected PendingIntent.${spec.name} signature" }
            method
        }
        VerificationCodeFactoryPolicy.skippedOptionalSpecs(resolved).forEach { spec ->
            HookHelper.log(
                "$tag: optional PendingIntent.${spec.name}" +
                    (if (spec.withBundle) "(bundle)" else "") +
                    " unavailable, skipped"
            )
        }

        // 所有可用工厂方法校验通过后再统一安装回调；任一挂载失败则回滚已安装项。
        VerificationCodeFactoryPolicy.installAtomically(
            resolved = resolved,
            install = { resolvedFactory ->
                val spec = resolvedFactory.spec
                val method = resolvedFactory.method
                HookHelper.hookAfter(method) { param ->
                    try {
                        if (!HookPrefs.getBoolean(key, false)) return@hookAfter
                        handlePendingIntent(param.args, spec.strict)
                    } catch (t: Throwable) {
                        HookHelper.log("$tag: PendingIntent.${method.name} failed", t)
                    }
                }
            },
            rollback = { handle -> handle.unhook() },
        )
    }

    private fun handlePendingIntent(args: List<Any?>, strict: Boolean) {
        val context = args.getOrNull(0) as? Context ?: return
        val intent = args.getOrNull(2) as? Intent ?: return
        val extras = intent.extras ?: return
        val rawText = extras.getString(VerificationCodePolicy.EXTRA_TEXT) ?: return
        val marked = VerificationCodePolicy.isMarkedVerificationIntent(
            isVerificationCodeExtra = extras.getBoolean(
                VerificationCodePolicy.EXTRA_IS_VERIFICATION_CODE,
                false,
            ),
            functionType = extras.getString(VerificationCodePolicy.EXTRA_FUNCTION_TYPE),
            componentClassName = intent.component?.className,
        )
        val code = VerificationCodePolicy.extractCode(rawText, marked, strict) ?: return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return

        synchronized(copyLock) {
            val now = SystemClock.elapsedRealtime()
            if (VerificationCodePolicy.isDuplicate(lastCode, lastAtMillis, code, now)) return
            val clip = ClipData.newPlainText(VerificationCodePolicy.CLIP_LABEL, code)
            val clipExtras = PersistableBundle()
            clipExtras.putBoolean(VerificationCodePolicy.CLIP_EXTRA, true)
            clip.description.extras = clipExtras
            clipboard.setPrimaryClip(clip)
            lastCode = code
            lastAtMillis = now
        }
        HookHelper.log("$tag: verification code copied")
    }

    private fun parameterTypes(withBundle: Boolean): Array<Class<*>> {
        val base = arrayOf(
            Context::class.java,
            Int::class.javaPrimitiveType!!,
            Intent::class.java,
            Int::class.javaPrimitiveType!!,
        )
        return if (withBundle) base + Bundle::class.java else base
    }
}

package cn.ianzb.hyperrefine.hook.incallui

import android.content.Context
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect

object InCallHeadUpPolicy {
    const val HOME_PACKAGE = "com.miui.home"

    fun shouldSuppressFullScreen(showUi: Boolean, topPackage: String?): Boolean =
        showUi && !topPackage.isNullOrEmpty() && topPackage != HOME_PACKAGE
}

class AnswerInHeadUpHook : BaseHook() {

    override val key: String = InCallKeys.ANSWER_IN_HEAD_UP

    override fun init() {
        val loader = target.classLoader
        val presenter = Reflect.findClass("com.android.incallui.InCallPresenter", loader)
        val answerIncomingCall = Reflect.findMethod(
            presenter,
            "answerIncomingCall",
            Context::class.java,
            String::class.java,
            Int::class.javaPrimitiveType!!,
            Boolean::class.javaPrimitiveType!!,
        )
        val processManager = Reflect.findClass("miui.process.ProcessManager", loader)
        HookHelper.hookBefore(answerIncomingCall) { param ->
            val showUi = param.args.getOrNull(3) as? Boolean ?: return@hookBefore
            if (!showUi) return@hookBefore
            val topPackage = runCatching {
                val info = Reflect.callStaticMethod(processManager, "getForegroundInfo") ?: return@runCatching null
                Reflect.getObjectField(info, "mForegroundPackageName") as? String
            }.onFailure { HookHelper.log("$tag: resolve foreground package failed", it) }.getOrNull()
            if (InCallHeadUpPolicy.shouldSuppressFullScreen(showUi, topPackage)) {
                param.setArg(3, false)
            }
        }
    }
}

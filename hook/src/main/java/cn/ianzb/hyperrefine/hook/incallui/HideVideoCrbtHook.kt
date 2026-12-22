package cn.ianzb.hyperrefine.hook.incallui

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect

class HideVideoCrbtHook : BaseHook() {

    override val key: String = InCallKeys.HIDE_VIDEO_CRBT

    override fun init() {
        val callClass = Reflect.findClass("com.android.incallui.Call", target.classLoader)
        val getVideoCall = Reflect.findMethod(callClass, "getVideoCall")
        val setPlayingVideoCrbt = Reflect.findMethod(
            callClass,
            "setPlayingVideoCrbt",
            Int::class.javaPrimitiveType!!,
            Boolean::class.javaPrimitiveType!!,
        )
        HookHelper.hookBefore(getVideoCall) { param ->
            param.setResultValue(null)
        }
        HookHelper.hookBefore(setPlayingVideoCrbt) { param ->
            param.setArg(0, 0)
            param.setArg(1, false)
        }
    }
}

package cn.ianzb.hyperrefine.hook.camera

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.dexkit.IDexKitList
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean
import org.luckypray.dexkit.result.MethodDataList

/**
 * 相机中的徕卡风格界面由静态门禁统一控制，
 * 只控制界面资源、配色、尺寸与部分设置展示，与普通拍照的徕卡生动开关独立。
 */
internal object LeicaUiDexKit {
    val flags: IDexKitList = IDexKitList { bridge ->
        val gate = CameraGateDexKit.resolve(bridge, M3Contract.LEGENDARY_ENTER_CLASS)
        HookHelper.log(
            "${M3Contract.TAG}: leica ui flag=${gate.flag?.let { "${it.declaredClassName}#${it.name}${it.methodSign}" }} " +
                "implementations=${gate.implementations.map { "${it.declaredClassName}#${it.name}" }} " +
                "flags=${gate.staticFlags.map { "${it.declaredClassName}#${it.name}${it.methodSign}" }}",
        )
        if (gate.staticFlags.isEmpty()) MethodDataList() else MethodDataList(gate.staticFlags)
    }
}

class LeicaUiHook : BaseHook() {
    override val tag = "LeicaUi"
    override val key = CameraKeys.CAMERA_LEICA_UI

    private var flags: List<Method> = emptyList()

    override fun useDexKit(): Boolean = true

    override fun initDexKit(): Boolean {
        flags = optionalMemberList<Method>("LeicaUiFlagsV1", LeicaUiDexKit.flags)
        HookHelper.log(
            "${M3Contract.TAG}: leica ui hooks resolved=${flags.map { "${it.declaringClass.name}#${it.name}" }}",
        )
        return flags.isNotEmpty()
    }

    override fun init() {
        var installed = 0
        for (flag in flags) {
            val logged = AtomicBoolean(false)
            runCatching {
                HookHelper.hookAfter(flag) { param ->
                    val original = param.result == true
                    if (!original) {
                        param.setResultValue(true)
                    }
                    if (logged.compareAndSet(false, true)) {
                        HookHelper.log(
                            "${M3Contract.TAG}: leica ui gate ${flag.declaringClass.name}#${flag.name} " +
                                "original=$original forced=true",
                        )
                    }
                }
            }.onSuccess { installed++ }.onFailure {
                HookHelper.log("${M3Contract.TAG}: hook ${flag.declaringClass.name}#${flag.name} failed", it)
            }
        }
        HookHelper.log("${M3Contract.TAG}: leica ui hooks installed=$installed checks=${flags.size}")
        check(installed > 0) { "leica ui flags not hooked" }
    }
}

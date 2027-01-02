package cn.ianzb.hyperrefine.hook.camera

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.dexkit.IDexKitList
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.result.MethodDataList

/**
 * 普通拍照等模式在创建「徕卡生动 / 徕卡经典 / 自然」风格项前，
 * 会检查设备能力门禁。该门禁同时控制拍摄会话的 CV 类型请求与顶栏风格入口。
 * 这里从组件自身调用的虚 `()Z` 门禁反推设备类体系内的全部实现，避免只 Hook 基类而漏掉子类覆写。
 */
internal object LeicaVibrantDexKit {
    private const val CV_TYPE_KEY_163 = "pref_camera_cv_type_key163"
    private const val MODE_PHOTO = 163

    val checks: IDexKitList = IDexKitList { bridge ->
        val anchor = bridge.findMethod(
            FindMethod().apply {
                matcher {
                    usingStrings(CV_TYPE_KEY_163)
                    paramCount(1)
                }
            },
        ).distinctBy { CameraGateDexKit.identity(it) }.singleOrNull()
        val configClass = anchor?.declaredClass
        if (configClass == null) {
            HookHelper.log("${M3Contract.TAG}: leica vibrant anchor unavailable")
            return@IDexKitList MethodDataList()
        }
        val configMethods = bridge.findMethod(
            FindMethod().apply {
                matcher {
                    declaredClass(configClass.name)
                }
            },
        ).distinctBy { CameraGateDexKit.identity(it) }
        val deviceInvokes = configMethods
            .flatMap { method ->
                method.invokes.filter { invoked ->
                    invoked.descriptor.endsWith("()Z") &&
                        !Modifier.isStatic(invoked.modifiers) &&
                        !Modifier.isAbstract(invoked.modifiers) &&
                        !CameraGateDexKit.isPlatform(invoked.declaredClassName) &&
                        !CameraGateDexKit.isAssignableTo(configClass, invoked.declaredClassName)
                }
            }
            .distinctBy { CameraGateDexKit.identity(it) }
        val deviceFlag = deviceInvokes.singleOrNull()
        if (deviceFlag == null) {
            HookHelper.log(
                "${M3Contract.TAG}: leica vibrant flag unavailable class=${configClass.name} " +
                    "invokes=${deviceInvokes.map { "${it.declaredClassName}#${it.name}" }}",
            )
            return@IDexKitList MethodDataList()
        }
        val candidates = bridge.findMethod(
            FindMethod().apply {
                matcher {
                    name(deviceFlag.name)
                    paramCount(0)
                    returnType("boolean")
                }
            },
        ).distinctBy { CameraGateDexKit.identity(it) }
        val selected = candidates.filter { candidate ->
            val declared = candidate.declaredClass ?: return@filter false
            !Modifier.isStatic(candidate.modifiers) &&
                !Modifier.isAbstract(candidate.modifiers) &&
                CameraGateDexKit.isAssignableTo(declared, deviceFlag.declaredClassName)
        }
        HookHelper.log(
            "${M3Contract.TAG}: leica vibrant anchor=${configClass.name} mode=$MODE_PHOTO " +
                "flag=${deviceFlag.declaredClassName}#${deviceFlag.name}${deviceFlag.methodSign} " +
                "candidates=${candidates.size} " +
                "selected=${selected.map { "${it.declaredClassName}#${it.name}${it.methodSign}" }}",
        )
        if (selected.isEmpty()) MethodDataList() else MethodDataList(selected)
    }
}

class LeicaVibrantHook : BaseHook() {
    override val tag = "LeicaVibrant"
    override val key = CameraKeys.CAMERA_LEICA_VIBRANT

    private var checks: List<Method> = emptyList()

    override fun useDexKit(): Boolean = true

    override fun initDexKit(): Boolean {
        checks = optionalMemberList<Method>("LeicaVibrantChecksV1", LeicaVibrantDexKit.checks)
        HookHelper.log(
            "${M3Contract.TAG}: leica vibrant hooks resolved=" +
                checks.map { "${it.declaringClass.name}#${it.name}" },
        )
        return checks.isNotEmpty()
    }

    override fun init() {
        var installed = 0
        for (check in checks) {
            val logged = AtomicBoolean(false)
            runCatching {
                HookHelper.hookAfter(check) { param ->
                    val original = param.result == true
                    if (!original) {
                        param.setResultValue(true)
                    }
                    if (logged.compareAndSet(false, true)) {
                        HookHelper.log(
                            "${M3Contract.TAG}: leica vibrant gate ${check.declaringClass.name}#${check.name} " +
                                "original=$original forced=true this=${param.thisObject?.javaClass?.name}",
                        )
                    }
                }
            }.onSuccess { installed++ }.onFailure {
                HookHelper.log("${M3Contract.TAG}: hook ${check.declaringClass.name}#${check.name} failed", it)
            }
        }
        HookHelper.log("${M3Contract.TAG}: leica vibrant hooks installed=$installed checks=${checks.size}")
        check(installed > 0) { "leica vibrant checks not hooked" }
    }
}

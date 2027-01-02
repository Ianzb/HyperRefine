package cn.ianzb.hyperrefine.hook.camera

import android.view.View
import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.dexkit.IDexKitList
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.result.MethodDataList

/**
 * 隐藏「找机位」智能构图提示：
 * - 新 UI 的 `SmartCompositionGuideView` 在显示时强制设为 GONE，隐藏取景框 / 目标框 / 箭头等引导层；
 * - `CompositionTipsManager.f(int, String, long)` 负责向预览层下发提示文字，直接跳过即可屏蔽所有构图提示；
 * - 不关闭智能构图本身，仅隐藏屏幕上的找机位视觉提示。
 */
internal object CameraCompositionDexKit {
    val guideVisibility: IDexKitList = IDexKitList { bridge ->
        val methods = bridge.findMethod(
            FindMethod().apply {
                matcher {
                    declaredClass("com.android.camera.fragment.smartComposition.SmartCompositionGuideView")
                    name("setVisibility")
                    paramCount(1)
                    returnType("void")
                }
            },
        ).distinctBy { CameraGateDexKit.identity(it) }
            .filter { it.methodSign == "(I)V" }
        HookHelper.log(
            "${M3Contract.TAG}: composition guide visibility=" +
                methods.map { "${it.declaredClassName}#${it.name}${it.methodSign}" },
        )
        if (methods.size == 1) MethodDataList(methods) else MethodDataList()
    }

    val tipsShow: IDexKitList = IDexKitList { bridge ->
        val anchors = bridge.findMethod(
            FindMethod().apply {
                matcher {
                    usingStrings("pref_smart_composition_tip_count_key")
                }
            },
        ).distinctBy { CameraGateDexKit.identity(it) }
        val classNames = anchors.map { it.declaredClassName }.distinct()
        val methods = classNames.flatMap { className ->
            bridge.findMethod(
                FindMethod().apply {
                    matcher {
                        declaredClass(className)
                        name("f")
                        paramCount(3)
                        returnType("void")
                    }
                },
            ).distinctBy { CameraGateDexKit.identity(it) }
        }.filter { it.methodSign == "(ILjava/lang/String;J)V" }
        HookHelper.log(
            "${M3Contract.TAG}: composition tips anchors=$classNames " +
                "methods=${methods.map { "${it.declaredClassName}#${it.name}${it.methodSign}" }}",
        )
        if (methods.size == 1) MethodDataList(methods) else MethodDataList()
    }
}

class CameraCompositionGuideHook : BaseHook() {
    override val tag = "CameraCompositionGuide"
    override val key = CameraKeys.CAMERA_HIDE_COMPOSITION_GUIDE

    private var guideVisibility: Method? = null
    private var tipsShow: Method? = null

    override fun useDexKit(): Boolean = true

    override fun initDexKit(): Boolean {
        guideVisibility = optionalMemberList<Method>("GuideVisibility", CameraCompositionDexKit.guideVisibility).singleOrNull()
        tipsShow = optionalMemberList<Method>("TipsShow", CameraCompositionDexKit.tipsShow).singleOrNull()
        HookHelper.log(
            "${M3Contract.TAG}: composition hide resolved guard=" +
                guideVisibility?.let { "${it.declaringClass.name}#${it.name}" } +
                " tips=" + tipsShow?.let { "${it.declaringClass.name}#${it.name}" },
        )
        return guideVisibility != null || tipsShow != null
    }

    override fun init() {
        var installed = 0
        val guide = guideVisibility
        if (guide != null) {
            val logged = AtomicBoolean(false)
            runCatching {
                HookHelper.hookBefore(guide) { param ->
                    val visibility = param.args.getOrNull(0) as? Int
                    if (visibility != null && visibility != View.GONE) {
                        param.setArg(0, View.GONE)
                        if (logged.compareAndSet(false, true)) {
                            HookHelper.log(
                                "${M3Contract.TAG}: composition guide visibility requested=$visibility -> gone",
                            )
                        }
                    }
                }
            }.onSuccess { installed++ }.onFailure {
                HookHelper.log("${M3Contract.TAG}: hook composition guide visibility failed", it)
            }
        }
        val tips = tipsShow
        if (tips != null) {
            val logged = AtomicBoolean(false)
            runCatching {
                HookHelper.hookBefore(tips) { param ->
                    param.setResultValue(null)
                    if (logged.compareAndSet(false, true)) {
                        HookHelper.log("${M3Contract.TAG}: composition tips suppressed")
                    }
                }
            }.onSuccess { installed++ }.onFailure {
                HookHelper.log("${M3Contract.TAG}: hook composition tips failed", it)
            }
        }
        HookHelper.log("${M3Contract.TAG}: composition hide hooks installed=$installed")
        check(installed > 0) { "composition hide hooks not installed" }
    }
}

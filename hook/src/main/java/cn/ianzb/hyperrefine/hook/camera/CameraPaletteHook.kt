package cn.ianzb.hyperrefine.hook.camera

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.dexkit.IDexKitList
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.matchers.MethodMatcher
import org.luckypray.dexkit.result.MethodDataList

internal object CameraPaletteDexKit {
    val styleVersion: IDexKitList = IDexKitList { bridge ->
        val palette = find(bridge) {
            usingStrings("pref_camera_style_edit_panel_type_key", "PALETTE")
        }
        HookHelper.log("${M3Contract.TAG}: camera palette requirement matches=${palette.size}")
        if (palette.isEmpty()) {
            MethodDataList()
        } else {
            val versions = find(bridge) {
                usingStrings("camera.feature.styleVersion")
                paramCount(0)
                returnType("int")
            }.distinctBy { it.methodSign }
            HookHelper.log("${M3Contract.TAG}: camera palette styleVersion matches=${versions.size}")
            if (versions.size == 1) MethodDataList(versions) else MethodDataList()
        }
    }

    private fun find(bridge: DexKitBridge, block: MethodMatcher.() -> Unit): MethodDataList =
        bridge.findMethod(FindMethod().apply { matcher { block() } })
}

class CameraPaletteHook : BaseHook() {
    override val tag = "CameraPalette"
    override val key = CameraKeys.PALETTE_CAMERA

    private var styleVersion: Method? = null

    override fun useDexKit(): Boolean = true

    override fun initDexKit(): Boolean {
        styleVersion = optionalMemberList<Method>("styleVersion", CameraPaletteDexKit.styleVersion).singleOrNull()
        return styleVersion != null
    }

    override fun init() {
        val method = styleVersion ?: error("styleVersion not resolved")
        HookHelper.hookAfter(method) { param ->
            val result = param.result as? Int
            if (result != null && result < 2) {
                param.setResultValue(2)
            }
        }
    }
}

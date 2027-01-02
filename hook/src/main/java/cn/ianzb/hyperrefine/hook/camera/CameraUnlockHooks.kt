package cn.ianzb.hyperrefine.hook.camera

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.dexkit.IDexKitList
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.result.MethodDataList

/**
 * 开启相机实验室：通过共享属性钩子让 `camera.lab.options` 返回 true，
 * 显示相机设置中的实验室入口（VideoModule 实验室与 CameraAdvancePreferenceFragment 中的高级选项）。
 */
class CameraLabOptionsHook : BaseHook() {
    override val tag = "CameraLabOptions"
    override val key = CameraKeys.ENABLE_LAB

    private var propertyReader: Method? = null

    override fun useDexKit(): Boolean = true

    override fun initDexKit(): Boolean {
        propertyReader = optionalMemberList<Method>("PropertyReader", CameraUnlockDexKit.propertyReader).singleOrNull()
        HookHelper.log(
            "${M3Contract.TAG}: lab options property reader=" +
                propertyReader?.let { "${it.declaringClass.name}#${it.name}" },
        )
        return propertyReader != null
    }

    override fun init() {
        val reader = propertyReader ?: error("property reader not resolved")
        check(CameraPropertyUnlock.install(reader)) { "property unlock hook not installed" }
        HookHelper.log("${M3Contract.TAG}: lab options hook installed")
    }
}

/**
 * 解锁人眼追焦：强制 `applyTrackEyeEnable` 使用的设备能力检查返回 true；
 * 与实验室开关联动，仅在两者同时开启时生效。
 */
class CameraEyeTrackingHook : BaseHook() {
    override val tag = "CameraEyeTracking"
    override val key = CameraKeys.UNLOCK_EYE_TRACKING

    private var gate: Method? = null

    override fun useDexKit(): Boolean = true

    override fun initDexKit(): Boolean {
        gate = optionalMemberList<Method>("EyeTrackingGate", CameraUnlockDexKit.eyeTrackingGate).singleOrNull()
        HookHelper.log(
            "${M3Contract.TAG}: eye tracking gate=" +
                gate?.let { "${it.declaringClass.name}#${it.name}" },
        )
        return gate != null
    }

    override fun init() {
        val method = gate ?: error("eye tracking gate not resolved")
        val logged = AtomicBoolean(false)
        HookHelper.hookBefore(method) { param ->
            val active = HookPrefs.getBoolean(CameraKeys.ENABLE_LAB, false) &&
                HookPrefs.getBoolean(key, false)
            if (active) {
                param.setResultValue(true)
                if (logged.compareAndSet(false, true)) {
                    HookHelper.log("${M3Contract.TAG}: eye tracking gate forced true")
                }
            }
        }
        HookHelper.log("${M3Contract.TAG}: eye tracking hook installed")
    }
}

/**
 * 解锁超高照片质量：设置页构造 JPEG 画质选项时通过设备能力门禁决定是否追加「超高」；
 * 强制该门禁返回 true 即可在照片设置里显示并选择，实际效果取决于硬件编码能力。
 */
class CameraUltraQualityHook : BaseHook() {
    override val tag = "CameraUltraQuality"
    override val key = CameraKeys.UNLOCK_ULTRA_QUALITY

    private var gate: Method? = null

    override fun useDexKit(): Boolean = true

    override fun initDexKit(): Boolean {
        gate = optionalMemberList<Method>("JpegQualityGate", CameraUnlockDexKit.jpegQualityGate).singleOrNull()
        HookHelper.log(
            "${M3Contract.TAG}: ultra quality gate=" +
                gate?.let { "${it.declaringClass.name}#${it.name}" },
        )
        return gate != null
    }

    override fun init() {
        val method = gate ?: error("ultra quality gate not resolved")
        val logged = AtomicBoolean(false)
        HookHelper.hookAfter(method) { param ->
            if (param.result == false) {
                param.setResultValue(true)
                if (logged.compareAndSet(false, true)) {
                    HookHelper.log(
                        "${M3Contract.TAG}: ultra quality gate forced true " +
                            "${method.declaringClass.name}#${method.name}",
                    )
                }
            }
        }
        HookHelper.log("${M3Contract.TAG}: ultra quality hook installed")
    }
}

/**
 * 解锁机型限制的隐藏拍摄模式。
 *
 * 每个开关对应一个或多个 `*ModuleEntry`：
 * - Hook `support()` 让 FeatureLoader 收录对应模式并呈现在「更多」中；
 * - 若 `support()` 仅调用一个设备能力门禁，则同步 Hook 该门禁的全部实现，
 *   避免设置项或模块内部再次检查时仍被禁用。
 */
class CameraHiddenModeHook(
    override val key: String,
    private val label: String,
    private val entryClasses: List<String>,
) : BaseHook() {
    override val tag: String = "CameraModeUnlock_$label"

    private val supportFinder: IDexKitList = IDexKitList { bridge ->
        val methods = entryClasses.flatMap { className ->
            bridge.findMethod(
                FindMethod().apply {
                    matcher {
                        declaredClass(className)
                        name("support")
                        paramCount(0)
                        returnType("boolean")
                    }
                },
            ).distinctBy { CameraGateDexKit.identity(it) }
        }.filter { it.methodSign == "()Z" }
            .distinctBy { CameraGateDexKit.identity(it) }
        HookHelper.log(
            "${M3Contract.TAG}: mode unlock $label support methods=" +
                methods.map { "${it.declaredClassName}#${it.name}${it.methodSign}" },
        )
        if (methods.isEmpty()) MethodDataList() else MethodDataList(methods)
    }

    private val gateFinder: IDexKitList = IDexKitList { bridge ->
        val gates = entryClasses.flatMap { className ->
            val gate = CameraGateDexKit.resolve(bridge, className)
            if (gate.entry == null || gate.flag == null) {
                emptyList()
            } else {
                gate.implementations
            }
        }.distinctBy { CameraGateDexKit.identity(it) }
        HookHelper.log(
            "${M3Contract.TAG}: mode unlock $label device gates=" +
                gates.map { "${it.declaredClassName}#${it.name}${it.methodSign}" },
        )
        if (gates.isEmpty()) MethodDataList() else MethodDataList(gates)
    }

    private var supports: List<Method> = emptyList()
    private var gates: List<Method> = emptyList()

    override fun useDexKit(): Boolean = true

    override fun initDexKit(): Boolean {
        supports = optionalMemberList<Method>("ModeSupport", supportFinder)
        gates = optionalMemberList<Method>("ModeGates", gateFinder)
        HookHelper.log(
            "${M3Contract.TAG}: mode unlock $label resolved supports=" +
                supports.map { "${it.declaringClass.name}#${it.name}" } +
                " gates=" + gates.map { "${it.declaringClass.name}#${it.name}" },
        )
        return supports.isNotEmpty()
    }

    override fun init() {
        var installed = 0
        for (method in supports + gates) {
            val logged = AtomicBoolean(false)
            runCatching {
                HookHelper.hookAfter(method) { param ->
                    if (param.result == false) {
                        param.setResultValue(true)
                        if (logged.compareAndSet(false, true)) {
                            HookHelper.log(
                                "${M3Contract.TAG}: mode unlock $label forced true " +
                                    "${method.declaringClass.name}#${method.name}",
                            )
                        }
                    }
                }
            }.onSuccess { installed++ }.onFailure {
                HookHelper.log(
                    "${M3Contract.TAG}: hook mode unlock $label " +
                        "${method.declaringClass.name}#${method.name} failed",
                    it,
                )
            }
        }
        HookHelper.log("${M3Contract.TAG}: mode unlock $label installed=$installed")
        check(installed > 0) { "mode unlock $label hooks not installed" }
    }
}

internal data class CameraModeUnlockSpec(
    val key: String,
    val label: String,
    val entries: List<String>,
)

internal val cameraModeUnlockSpecs = listOf(
    CameraModeUnlockSpec(
        CameraKeys.UNLOCK_MODE_AI_WATERMARK,
        "AiWatermark",
        listOf("com.android.camera.features.mode.aiwatermark.AIWaterModuleEntry"),
    ),
    CameraModeUnlockSpec(
        CameraKeys.UNLOCK_MODE_NIGHT,
        "Night",
        listOf(
            "com.android.camera.features.mode.night.photo.NightModuleEntry",
            "com.android.camera.features.mode.night.video.NightVideoModuleEntry",
        ),
    ),
    CameraModeUnlockSpec(
        CameraKeys.UNLOCK_MODE_MOON,
        "Moon",
        listOf("com.android.camera.features.mode.moon.MoonModuleEntry"),
    ),
    CameraModeUnlockSpec(
        CameraKeys.UNLOCK_MODE_STREET,
        "Street",
        listOf(
            "com.android.camera.features.mode.street.StreetModuleEntry",
            "com.android.camera.features.mode.equipstreet.EquipStreetModuleEntry",
        ),
    ),
    CameraModeUnlockSpec(
        CameraKeys.UNLOCK_MODE_CINEMATIC,
        "Cinematic",
        listOf("com.android.camera.features.mode.cinematic.CinematicModuleEntry"),
    ),
    CameraModeUnlockSpec(
        CameraKeys.UNLOCK_MODE_POLAROID,
        "Polaroid",
        listOf("com.android.camera.features.mode.polaroid.PolaroidModuleEntry"),
    ),
    CameraModeUnlockSpec(
        CameraKeys.UNLOCK_MODE_PIXEL,
        "Pixel",
        listOf("com.android.camera.features.mode.pixel.PixelModuleEntry"),
    ),
    CameraModeUnlockSpec(
        CameraKeys.UNLOCK_MODE_DOC,
        "Doc",
        listOf("com.android.camera.features.mode.doc.DocModuleEntry"),
    ),
    CameraModeUnlockSpec(
        CameraKeys.UNLOCK_MODE_CLONE,
        "Clone",
        listOf("com.android.camera.features.mode.clone.CloneModuleEntry"),
    ),
    CameraModeUnlockSpec(
        CameraKeys.UNLOCK_MODE_ID_PHOTO,
        "IdPhoto",
        listOf("com.android.camera.features.mode.idphoto.IdPhotoModuleEntry"),
    ),
)

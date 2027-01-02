package cn.ianzb.hyperrefine.hook.camera

import cn.ianzb.hyperrefine.hook.dexkit.IDexKitList
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.atomic.AtomicBoolean
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.result.MethodDataList

/**
 * 相机 6.7 进阶解锁共用的 DexKit 锚点。
 *
 * 均按实际调用关系 / 字符串锚点定位，不依赖可能随版本变化的类名：
 * - 系统属性读取器，同时承载视频水印与实验室开关；
 * - JPEG 画质门禁：设置页构造 `pref_camera_jpegquality_key` 时调用的无参布尔设备能力；
 * - 人眼追焦门禁：`applyTrackEyeEnable: ` 日志调用方使用的单参静态布尔能力；
 * - 水印资源版本检查：`writeVersion: dataVersion > assetVersion`，用于在资源缺失时触发重新拷贝。
 */
internal object CameraUnlockDexKit {
    val propertyReader: IDexKitList = IDexKitList { bridge ->
        val matches = bridge.findMethod(
            FindMethod().apply {
                matcher {
                    usingStrings(
                        "getBoolean",
                        "SystemProperties",
                        "Exception while getting system property: ",
                    )
                    paramCount(2)
                    returnType("boolean")
                    modifiers(Modifier.PUBLIC or Modifier.STATIC)
                }
            },
        ).distinctBy { CameraGateDexKit.identity(it) }
            .filter { it.methodSign == "(Ljava/lang/String;Z)Z" }
        HookHelper.log(
            "${M3Contract.TAG}: unlock property reader matches=" +
                matches.map { "${it.declaredClassName}#${it.name}${it.methodSign}" },
        )
        if (matches.size == 1) MethodDataList(matches) else MethodDataList()
    }

    val jpegQualityGate: IDexKitList = IDexKitList { bridge ->
        val flags = bridge.findMethod(
            FindMethod().apply {
                matcher {
                    returnType("boolean")
                    paramCount(0)
                    addCaller {
                        declaredClass { usingEqStrings("pref_camera_jpegquality_key") }
                        modifiers(Modifier.PUBLIC or Modifier.STATIC)
                        paramCount(0)
                        addInvoke("Landroid/content/res/Resources;->getString(I)Ljava/lang/String;")
                    }
                }
            },
        ).distinctBy { CameraGateDexKit.identity(it) }
            .filter {
                it.methodSign == "()Z" &&
                    !Modifier.isAbstract(it.modifiers) &&
                    !CameraGateDexKit.isPlatform(it.declaredClassName)
            }
        HookHelper.log(
            "${M3Contract.TAG}: unlock ultra quality flags=" +
                flags.map { "${it.declaredClassName}#${it.name}${it.methodSign}" },
        )
        if (flags.size == 1) MethodDataList(flags) else MethodDataList()
    }

    val eyeTrackingGate: IDexKitList = IDexKitList { bridge ->
        val flags = bridge.findMethod(
            FindMethod().apply {
                matcher {
                    returnType("boolean")
                    paramCount(1)
                    modifiers(Modifier.PUBLIC or Modifier.STATIC)
                    addCaller {
                        usingStrings("applyTrackEyeEnable: ")
                        modifiers(Modifier.PUBLIC or Modifier.STATIC)
                        paramCount(3)
                    }
                }
            },
        ).distinctBy { CameraGateDexKit.identity(it) }
            .filter { !CameraGateDexKit.isPlatform(it.declaredClassName) }
        HookHelper.log(
            "${M3Contract.TAG}: unlock eye tracking flags=" +
                flags.map { "${it.declaredClassName}#${it.name}${it.methodSign}" },
        )
        if (flags.size == 1) MethodDataList(flags) else MethodDataList()
    }

    val watermarkDebugGate: IDexKitList = IDexKitList { bridge ->
        val flags = bridge.findMethod(
            FindMethod().apply {
                matcher {
                    usingStrings("camera.cloud.watermark.debug")
                }
            },
        ).distinctBy { CameraGateDexKit.identity(it) }
            .filter { it.paramCount == 0 && !CameraGateDexKit.isPlatform(it.declaredClassName) }
        HookHelper.log(
            "${M3Contract.TAG}: unlock watermark debug flags=" +
                flags.map { "${it.declaredClassName}#${it.name}${it.methodSign}" },
        )
        if (flags.size == 1) MethodDataList(flags) else MethodDataList()
    }

    val assetVersionCheck: IDexKitList = IDexKitList { bridge ->
        val byAnchor = bridge.findMethod(
            FindMethod().apply {
                matcher {
                    usingStrings("writeVersion: dataVersion > assetVersion")
                    paramCount(2)
                    returnType("boolean")
                }
            },
        ).distinctBy { CameraGateDexKit.identity(it) }
            .filter { it.methodSign == "(Ljava/io/File;I)Z" }
        val fallback = if (byAnchor.isEmpty()) {
            bridge.findMethod(
                FindMethod().apply {
                    matcher {
                        declaredClass("W8.a")
                        name("m")
                        paramCount(2)
                        returnType("boolean")
                    }
                },
            ).distinctBy { CameraGateDexKit.identity(it) }
                .filter { it.methodSign == "(Ljava/io/File;I)Z" }
        } else {
            emptyList()
        }
        val selected = (byAnchor + fallback).distinctBy { CameraGateDexKit.identity(it) }
        HookHelper.log(
            "${M3Contract.TAG}: unlock watermark version check=" +
                selected.map { "${it.declaredClassName}#${it.name}${it.methodSign}" },
        )
        if (selected.size == 1) MethodDataList(selected) else MethodDataList()
    }
}

/**
 * 属性读取钩子由水印与实验室功能共用，只安装一次，回调按当前配置动态判断。
 */
internal object CameraPropertyUnlock {
    private const val LAB_OPTIONS_PROPERTY = "camera.lab.options"
    private val watermarkProperties = setOf(
        "persist.camera.feature.video_watermark",
        "camera.cloud.watermark.debug",
        "camera.cloud.watermark.nolimit",
    )
    private val installed = AtomicBoolean(false)

    fun install(reader: Method): Boolean {
        if (!installed.compareAndSet(false, true)) return true
        val result = runCatching {
            HookHelper.hookBefore(reader) { param ->
                val name = param.args.getOrNull(0) as? String ?: return@hookBefore
                val force = when (name) {
                    LAB_OPTIONS_PROPERTY ->
                        HookPrefs.getBoolean(CameraKeys.ENABLE_LAB, false)
                    in watermarkProperties ->
                        HookPrefs.getBoolean(CameraKeys.CAMERA_WATERMARK_UNLOCK, false)
                    else -> false
                }
                if (force) {
                    param.setResultValue(true)
                }
            }
        }
        if (result.isFailure) {
            installed.set(false)
            HookHelper.log(
                "${M3Contract.TAG}: install property unlock hook failed",
                result.exceptionOrNull() ?: IllegalStateException("property hook failed"),
            )
            return false
        }
        HookHelper.log(
            "${M3Contract.TAG}: property unlock hook installed " +
                "${reader.declaringClass.name}#${reader.name}",
        )
        return true
    }
}

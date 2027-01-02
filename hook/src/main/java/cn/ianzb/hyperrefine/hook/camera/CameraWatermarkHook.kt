package cn.ianzb.hyperrefine.hook.camera

import cn.ianzb.hyperrefine.hook.base.BaseHook
import cn.ianzb.hyperrefine.hook.prefs.HookPrefs
import cn.ianzb.hyperrefine.hook.xposed.HookHelper
import cn.ianzb.hyperrefine.hook.xposed.Reflect
import java.io.File
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 解锁相机内含水印：
 * - 属性钩子让 `persist.camera.feature.video_watermark`、`camera.cloud.watermark.debug`
 *   与 `camera.cloud.watermark.nolimit` 返回 true，启用视频水印入口并跳过年份、地区、机型、
 *   主题与系统属性等 limitation 过滤；
 * - 兜底 Hook 视频水印门禁与云水印调试门禁，防止静态字段在水印初始化前已被缓存为 false；
 * - 水印资源版本检查在水印目录缺少内置样式时返回 false，触发从 APK 重新拷贝全部水印资源。
 */
class CameraWatermarkHook : BaseHook() {
    override val tag = "CameraWatermark"
    override val key = CameraKeys.CAMERA_WATERMARK_UNLOCK

    private var propertyReader: Method? = null
    private var debugGate: Method? = null
    private var assetVersionCheck: Method? = null

    override fun useDexKit(): Boolean = true

    override fun initDexKit(): Boolean {
        propertyReader = optionalMemberList<Method>("PropertyReader", CameraUnlockDexKit.propertyReader).singleOrNull()
        debugGate = optionalMemberList<Method>("WatermarkDebugGate", CameraUnlockDexKit.watermarkDebugGate).singleOrNull()
        assetVersionCheck = optionalMemberList<Method>("AssetVersionCheck", CameraUnlockDexKit.assetVersionCheck).singleOrNull()
        HookHelper.log(
            "${M3Contract.TAG}: watermark unlock resolved propertyReader=" +
                propertyReader?.let { "${it.declaringClass.name}#${it.name}" } +
                " debugGate=" + debugGate?.let { "${it.declaringClass.name}#${it.name}" } +
                " assetVersionCheck=" + assetVersionCheck?.let { "${it.declaringClass.name}#${it.name}" },
        )
        return propertyReader != null || debugGate != null
    }

    override fun init() {
        var installed = 0
        val reader = propertyReader
        if (reader != null && CameraPropertyUnlock.install(reader)) {
            installed++
        }

        val debug = debugGate
        if (debug != null) {
            val logged = AtomicBoolean(false)
            runCatching {
                HookHelper.hookAfter(debug) { param ->
                    if (param.result == false) {
                        param.setResultValue(true)
                        if (logged.compareAndSet(false, true)) {
                            HookHelper.log(
                                "${M3Contract.TAG}: watermark debug gate forced true " +
                                    "${debug.declaringClass.name}#${debug.name}",
                            )
                        }
                    }
                }
            }.onSuccess { installed++ }.onFailure {
                HookHelper.log("${M3Contract.TAG}: hook watermark debug gate failed", it)
            }
        }

        // 视频水印总门禁；加载视频水印门禁类前属性钩子已就绪，静态字段会直接读到 true。
        val videoGate = runCatching {
            val teB = Reflect.loadTargetClass("Te.b", target.classLoader)
            findMethodInHierarchy(teB, "G1")
        }.onFailure {
            HookHelper.log("${M3Contract.TAG}: resolve watermark video gate failed", it)
        }.getOrNull()
        if (videoGate != null && videoGate.parameterCount == 0 && videoGate.returnType == Boolean::class.javaPrimitiveType) {
            val logged = AtomicBoolean(false)
            runCatching {
                HookHelper.hookAfter(videoGate) { param ->
                    if (param.result == false) {
                        param.setResultValue(true)
                        if (logged.compareAndSet(false, true)) {
                            HookHelper.log(
                                "${M3Contract.TAG}: watermark video gate forced true " +
                                    "${videoGate.declaringClass.name}#${videoGate.name}",
                            )
                        }
                    }
                }
            }.onSuccess { installed++ }.onFailure {
                HookHelper.log("${M3Contract.TAG}: hook watermark video gate failed", it)
            }
        } else {
            HookHelper.log("${M3Contract.TAG}: watermark video gate unavailable")
        }

        installAssetRestoreHook()
        HookHelper.log("${M3Contract.TAG}: watermark unlock hooks installed=$installed")
        check(installed > 0) { "watermark unlock hooks not installed" }
    }

    private fun installAssetRestoreHook() {
        val method = assetVersionCheck ?: return
        val logged = AtomicBoolean(false)
        runCatching {
            HookHelper.hookAfter(method) { param ->
                if (param.result != true) return@hookAfter
                if (!HookPrefs.getBoolean(key, false)) return@hookAfter
                val versionFile = param.args.getOrNull(0) as? File ?: return@hookAfter
                val root = versionFile.parentFile ?: return@hookAfter
                val missing = if (root.name.contains("video_watermarks")) {
                    hasMissingVideo(root)
                } else {
                    hasMissingPhoto(root)
                }
                if (missing) {
                    param.setResultValue(false)
                    if (logged.compareAndSet(false, true)) {
                        HookHelper.log(
                            "${M3Contract.TAG}: watermark assets incomplete under ${root.absolutePath}, force recopy",
                        )
                    }
                }
            }
        }.onSuccess {
            HookHelper.log("${M3Contract.TAG}: watermark asset restore hook installed")
        }.onFailure {
            HookHelper.log("${M3Contract.TAG}: hook watermark asset restore failed", it)
        }
    }

    private fun hasMissingPhoto(root: File): Boolean =
        countStyles(root) < PHOTO_STYLE_COUNT ||
            PHOTO_MARKERS.any { relative -> !File(root, "$relative/config.json").isFile }

    private fun hasMissingVideo(root: File): Boolean =
        countStyles(root) < VIDEO_STYLE_COUNT ||
            VIDEO_MARKERS.any { relative -> !File(root, "$relative/config.json").isFile }

    private fun countStyles(root: File): Int {
        val groups = root.listFiles() ?: return 0
        var count = 0
        for (group in groups) {
            if (!group.isDirectory) continue
            val styles = group.listFiles() ?: continue
            for (style in styles) {
                if (style.isDirectory && File(style, "config.json").isFile) {
                    count++
                }
            }
        }
        return count
    }

    private companion object {
        const val PHOTO_STYLE_COUNT = 43
        const val VIDEO_STYLE_COUNT = 4
        val PHOTO_MARKERS = listOf(
            "classic/17",
            "disney/31",
            "film/12",
            "leica/1",
            "leica/111",
            "standard/6",
            "tag/9",
        )
        val VIDEO_MARKERS = listOf(
            "standard/125",
            "standard/126",
            "standard/127",
            "standard/128",
        )
    }
}

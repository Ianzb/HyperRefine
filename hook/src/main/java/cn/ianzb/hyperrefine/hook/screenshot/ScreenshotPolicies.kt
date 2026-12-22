package cn.ianzb.hyperrefine.hook.screenshot

object ScreenshotCropPolicy {
    /** 裁剪输出至少保留 1 像素，避免创建 0 尺寸位图。 */
    const val MIN_CROP_SIZE = 1

    fun forcedMinSize(enabled: Boolean): Int? = if (enabled) MIN_CROP_SIZE else null
}

object ScreenshotClipboardPolicy {
    /**
     * `Util.p(Context)` 返回 true 表示禁用剪贴板写入（不支持超级剪贴板或安全设置关闭），
     * 解除限制时强制返回 false。
     */
    fun clipboardDisabledOverride(enabled: Boolean): Boolean? = if (enabled) false else null
}

object ScreenshotPrivacyMarkingPolicy {
    fun forcedSupport(enabled: Boolean): Boolean? = if (enabled) true else null
}

object ScreenshotKeepOriginalPolicy {
    /**
     * 编辑保存调用固定为 (删除源=true, 删除导出=false, 彻底删除源=false, 彻底删除导出=false)；
     * 显式删除与系统分享删除的布尔组合均不同。
     */
    fun isSaveShape(
        deleteSource: Boolean,
        deleteExport: Boolean,
        thoroughSource: Boolean,
        thoroughExport: Boolean,
    ): Boolean = deleteSource && !deleteExport && !thoroughSource && !thoroughExport

    fun shouldRetainSource(
        enabled: Boolean,
        sourceUriPresent: Boolean,
        deleteSource: Boolean,
        deleteExport: Boolean,
        thoroughSource: Boolean,
        thoroughExport: Boolean,
    ): Boolean = enabled &&
        sourceUriPresent &&
        isSaveShape(deleteSource, deleteExport, thoroughSource, thoroughExport)
}

object ScreenshotSavePathPolicy {
    const val RELATIVE_PATH = "Pictures/Screenshots"

    fun legacyUsePicturesOverride(enabled: Boolean): Boolean? = if (enabled) true else null

    fun modernRelativePathOverride(enabled: Boolean): String? = if (enabled) RELATIVE_PATH else null
}

object ScreenshotShellDeviceCodePolicy {
    const val MAX_CODE_LENGTH = 64
    private val VALID_CODE = Regex("^[A-Za-z0-9_-]{1,64}\\z")

    fun sanitize(raw: String?): String? {
        val code = raw?.trim().orEmpty()
        if (code.isEmpty() || code.length > MAX_CODE_LENGTH) return null
        return code.takeIf { VALID_CODE.matches(it) }
    }

    fun candidateDeviceArgument(
        originalDevice: String,
        argument: String?,
        customCode: String?,
    ): String? {
        val code = sanitize(customCode) ?: return null
        val arg = argument ?: return null
        if (originalDevice.isEmpty()) return null
        return when {
            arg == originalDevice -> code
            arg.startsWith(originalDevice + "_") -> code + arg.substring(originalDevice.length)
            else -> null
        }
    }

    /** 仅当自定义机型在本地内置资源表中可解析时才改写参数，未知机型保持原行为。 */
    fun rewriteKnownDeviceArgument(
        originalDevice: String,
        argument: String?,
        customCode: String?,
        builtInResourceIds: Map<*, *>,
    ): String? {
        val candidate = candidateDeviceArgument(originalDevice, argument, customCode) ?: return null
        return candidate.takeIf { builtInResourceIds.containsKey(it) }
    }

    /** 仅当云端下发数据的设备名就是自定义机型时才改写，避免破坏原有设备匹配。 */
    fun shouldRewriteCloudDevice(
        argument: String?,
        originalDevice: String,
        customCode: String?,
        cloudDeviceName: String?,
    ): String? {
        val code = sanitize(customCode) ?: return null
        if (originalDevice.isEmpty() || argument != originalDevice) return null
        if (cloudDeviceName != code) return null
        return code
    }

    fun lookupBuiltIn(
        customCode: String?,
        color: String?,
        builtInResourceIds: Map<*, *>,
    ): Long? {
        val code = sanitize(customCode) ?: return null
        val palette = color?.trim()?.takeIf { it.isNotEmpty() }
        if (palette != null) {
            val colored = builtInResourceIds[code + "_" + palette]
            if (colored is Number) return colored.toLong()
        }
        val base = builtInResourceIds[code]
        return (base as? Number)?.toLong()
    }
}

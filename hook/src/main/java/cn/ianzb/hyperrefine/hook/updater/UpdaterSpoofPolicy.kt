package cn.ianzb.hyperrefine.hook.updater

data class UpdaterSpoofValues(
    val bigVersion: String? = null,
    val xmsVersion: String? = null,
    val miuiVersion: String? = null,
    val androidVersion: String? = null,
    val device: String? = null,
)

object UpdaterSpoofPolicy {
    const val PROP_BIG_VERSION = "ro.miui.ui.version.name"
    const val PROP_XMS_VERSION = "persist.sys.xms.version"
    const val PROP_XMS_INCREMENTAL = "ro.mi.xms.version.incremental"
    const val PROP_MIUI_VERSION = "ro.mi.os.version.incremental"
    const val PROP_BUILD_INCREMENTAL = "ro.build.version.incremental"
    const val PROP_OS_VERSION_NAME = "ro.mi.os.version.name"
    const val PROP_DEVICE = "ro.product.mod_device"

    fun sanitize(raw: String?): String? = raw?.trim()?.takeIf { it.isNotEmpty() }

    fun parse(
        bigVersion: String?,
        xmsVersion: String?,
        miuiVersion: String?,
        androidVersion: String?,
        device: String?,
    ): UpdaterSpoofValues = UpdaterSpoofValues(
        bigVersion = sanitize(bigVersion),
        xmsVersion = sanitize(xmsVersion),
        miuiVersion = sanitize(miuiVersion),
        androidVersion = sanitize(androidVersion),
        device = sanitize(device),
    )

    fun activeKeys(
        bigVersion: String?,
        xmsVersion: String?,
        miuiVersion: String?,
        androidVersion: String?,
        device: String?,
    ): List<String> = buildList {
        if (sanitize(bigVersion) != null) add(UpdaterKeys.BIG_VERSION)
        if (sanitize(xmsVersion) != null) add(UpdaterKeys.XMS_VERSION)
        if (sanitize(miuiVersion) != null) add(UpdaterKeys.MIUI_VERSION)
        if (sanitize(androidVersion) != null) add(UpdaterKeys.ANDROID_VERSION)
        if (sanitize(device) != null) add(UpdaterKeys.DEVICE)
    }

    fun osCodeFromVersion(miuiVersion: String?): String? {
        val version = sanitize(miuiVersion) ?: return null
        val parts = version.split('.')
        if (parts.size < 3) return null
        val segments = parts.take(3).map { it.trim() }
        if (segments.any { it.isEmpty() }) return null
        return segments.joinToString(".")
    }

    fun propertyOverride(key: String?, values: UpdaterSpoofValues): String? = when (key) {
        PROP_BIG_VERSION -> values.bigVersion
        PROP_XMS_VERSION, PROP_XMS_INCREMENTAL -> values.xmsVersion
        PROP_MIUI_VERSION, PROP_BUILD_INCREMENTAL -> values.miuiVersion
        PROP_OS_VERSION_NAME -> osCodeFromVersion(values.miuiVersion)
        PROP_DEVICE -> values.device
        else -> null
    }
}

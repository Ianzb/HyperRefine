package cn.ianzb.hyperrefine.hook.misound

/**
 * 多应用音量控制广播的身份与参数校验策略（纯 Kotlin，可单测）。
 *
 * 只信任系统解析出的发送者 UID + 包名列表；UID 无法确认时直接拒绝，不采信广播自带的来源声明。
 */
object AppVolumeControlPolicy {

    const val SYSTEMUI_PACKAGE = "com.android.systemui"
    const val MODULE_PACKAGE = "cn.ianzb.hyperrefine"

    private val TRUSTED_SENDERS = setOf(SYSTEMUI_PACKAGE, MODULE_PACKAGE)
    private val PACKAGE_NAME_REGEX =
        Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")

    fun isTrustedSender(
        senderUid: Int,
        senderPackages: List<String>?,
        allowedPackages: Set<String> = TRUSTED_SENDERS,
    ): Boolean {
        if (senderUid < 0 || senderPackages == null || senderPackages.isEmpty()) return false
        val owned = senderPackages
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        if (owned.isEmpty()) return false
        return owned.any { it in allowedPackages }
    }

    fun isValidTargetPackage(packageName: String): Boolean =
        packageName.length in 1..255 && PACKAGE_NAME_REGEX.matches(packageName)

    fun isValidSetVolumeRequest(
        senderUid: Int,
        senderPackages: List<String>?,
        packageName: String?,
        targetUid: Int,
        volume: Float,
    ): Boolean {
        if (!isTrustedSender(senderUid, senderPackages)) return false
        if (packageName == null || !isValidTargetPackage(packageName)) return false
        if (targetUid < 0) return false
        if (!volume.isFinite() || volume < 0f || volume > 1f) return false
        return true
    }
}

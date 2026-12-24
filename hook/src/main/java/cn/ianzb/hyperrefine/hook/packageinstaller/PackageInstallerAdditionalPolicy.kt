package cn.ianzb.hyperrefine.hook.packageinstaller

import java.lang.reflect.Modifier
import java.util.Locale

data class InstallerApkInfoSnapshot(
    val packageName: String? = null,
    val versionName: String? = null,
    val versionCode: Int? = null,
    val installedVersionName: String? = null,
    val installedVersionCode: Int? = null,
    val fileSize: Long? = null,
    val fileSizeText: String? = null,
    val targetSdk: Int? = null,
    val abi: String? = null,
    val signatureSha256: String? = null,
    val splitCount: Int? = null,
    val is32Bit: Boolean? = null,
)

object PackageInstallerAdditionalPolicy {
    const val REVIEW_HINT_RESOURCE = "install_hint_not_checked_hint"

    fun matchesReviewHint(texts: List<CharSequence?>, target: String?): Boolean {
        val needle = target?.trim().orEmpty()
        if (needle.isEmpty()) return false
        return texts.any { text -> text != null && text.toString().contains(needle) }
    }

    fun isEligibleHintBuilder(
        name: String,
        returnType: Class<*>,
        modifiers: Int,
        viewClass: Class<*>,
    ): Boolean =
        name != "<init>" && name != "<clinit>" &&
            !Modifier.isAbstract(modifiers) && !Modifier.isNative(modifiers) &&
            !returnType.isPrimitive && returnType != Void.TYPE && returnType != java.lang.Void::class.java &&
            returnType.isAssignableFrom(viewClass)

    fun formatMoreApkInfo(info: InstallerApkInfoSnapshot): String {
        val lines = ArrayList<String>()
        info.packageName?.trim()?.takeIf { it.isNotEmpty() }?.let { lines += "包名：$it" }

        val versionName = info.versionName?.trim()?.takeIf { it.isNotEmpty() }
        val versionCode = info.versionCode
        if (versionName != null || versionCode != null) {
            val version = when {
                versionName != null && versionCode != null -> "$versionName ($versionCode)"
                versionName != null -> versionName
                else -> versionCode.toString()
            }
            lines += "版本：$version"
        }

        val installedName = info.installedVersionName?.trim()?.takeIf { it.isNotEmpty() }
        val installedCode = info.installedVersionCode?.takeIf { it > 0 }
        if (installedName != null || installedCode != null) {
            val installed = when {
                installedName != null && installedCode != null -> "$installedName ($installedCode)"
                installedName != null -> installedName
                else -> installedCode.toString()
            }
            lines += "已安装版本：$installed"
        }

        val sizeText = info.fileSizeText?.trim()?.takeIf { it.isNotEmpty() }
            ?: info.fileSize?.takeIf { it > 0 }?.let(::formatByteSize)
        if (sizeText != null) lines += "大小：$sizeText"

        info.targetSdk?.takeIf { it > 0 }?.let { lines += "目标 SDK：$it" }

        val abi = info.abi?.trim()?.takeIf { it.isNotEmpty() }
        val bit = if (info.is32Bit == true) "32 位" else null
        if (abi != null || bit != null) {
            lines += "架构：" + listOfNotNull(abi, bit).joinToString(" / ")
        }

        info.splitCount?.takeIf { it > 1 }?.let { lines += "分包数量：$it" }

        info.signatureSha256?.trim()?.takeIf { it.isNotEmpty() }?.let { lines += "签名 SHA-256：$it" }
        return lines.joinToString("\n")
    }

    private fun formatByteSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val units = arrayOf("KB", "MB", "GB", "TB")
        var value = bytes.toDouble()
        var unitIndex = -1
        while (value >= 1024.0 && unitIndex < units.lastIndex) {
            value /= 1024.0
            unitIndex++
        }
        return "${String.format(Locale.US, "%.1f", value)} ${units[unitIndex]}"
    }
}

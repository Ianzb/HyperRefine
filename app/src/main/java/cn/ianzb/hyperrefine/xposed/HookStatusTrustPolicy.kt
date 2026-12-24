package cn.ianzb.hyperrefine.xposed

import cn.ianzb.hyperrefine.hook.status.HookStatusTargets
import cn.ianzb.hyperrefine.prefs.OptionSpec

/**
 * Hook 状态上报的身份与内容校验策略（纯 Kotlin，可单测）。
 *
 * 只信任系统解析出的发送者 UID + 包名列表，完全不使用发送方自报的包名兜底。
 */
object HookStatusTrustPolicy {

    const val MAX_REPORTED_KEYS = 4096
    const val MAX_SOURCE_LENGTH = 255
    const val MAX_PROCESS_LENGTH = 255
    const val MAX_START_TOKEN_LENGTH = 128

    private val SOURCE_PACKAGE_REGEX =
        Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+|android|system")
    private val PROCESS_NAME_REGEX = Regex("[A-Za-z0-9_.:-]+")
    private val START_TOKEN_REGEX = Regex("[A-Za-z0-9_-]+")

    /**
     * 解析可信来源包：要求 UID 可用且来源包确实属于该 UID（含共享 UID / 多用户情况）。
     * 任何无法确认身份的情况都返回 `null`。
     */
    fun verifiedSource(
        senderUid: Int,
        senderPackages: Collection<String>?,
        declaredSource: String?,
    ): String? {
        if (senderUid < 0 || senderPackages == null) return null
        val declared = declaredSource?.trim() ?: return null
        if (!isValidSourcePackage(declared)) return null
        val owned = senderPackages
            .asSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        if (owned.isEmpty() || declared !in owned) return null
        return declared
    }

    fun isValidSourcePackage(value: String): Boolean =
        value.length in 1..MAX_SOURCE_LENGTH && SOURCE_PACKAGE_REGEX.matches(value)

    fun isValidProcessName(value: String): Boolean =
        value.length in 1..MAX_PROCESS_LENGTH && PROCESS_NAME_REGEX.matches(value)

    fun isValidStartToken(value: String?): Boolean =
        value == null || (value.length in 1..MAX_START_TOKEN_LENGTH && START_TOKEN_REGEX.matches(value))

    fun rawKeyListWithinLimit(keys: List<String>?): Boolean =
        keys == null || keys.size <= MAX_REPORTED_KEYS

    /**
     * 按注册信息过滤来源可上报的键：键必须存在且目标包包含来源包；
     * 目标包为空的键只接受已声明目标包来源，避免任意应用伪造。
     */
    fun filterAllowedKeys(
        keys: List<String>?,
        specs: Map<String, OptionSpec>,
        sourcePackage: String,
        declared: Set<String>? = null,
    ): List<String> {
        if (keys == null || keys.isEmpty() || keys.size > MAX_REPORTED_KEYS) return emptyList()
        val sourceIsDeclared = declared?.contains(HookStatusTargets.canonical(sourcePackage))
            ?: specs.values.any { HookStatusTargets.matches(it.targetPackages, sourcePackage) }
        val out = ArrayList<String>(keys.size)
        val seen = HashSet<String>(keys.size)
        for (raw in keys) {
            if (raw.isEmpty() || raw.length > 160 || !seen.add(raw)) continue
            val spec = specs[raw] ?: continue
            val allowed = if (spec.targetPackages.isEmpty()) {
                sourceIsDeclared
            } else {
                HookStatusTargets.matches(spec.targetPackages, sourcePackage)
            }
            if (allowed) out.add(raw)
        }
        return out
    }
}

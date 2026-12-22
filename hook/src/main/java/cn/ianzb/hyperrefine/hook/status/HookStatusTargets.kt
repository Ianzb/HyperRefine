package cn.ianzb.hyperrefine.hook.status

/**
 * Hook 目标包名归一化。
 *
 * libxposed 把 system_server 暴露为 `android`，而配置与 Load 侧习惯写作 `system`；
 * 两者在作用域授权、状态判定与上报接收中必须视为同一个目标。
 */
object HookStatusTargets {

    const val SYSTEM = "system"
    const val ANDROID = "android"

    fun canonical(packageName: String): String = when (packageName) {
        SYSTEM, ANDROID -> SYSTEM
        else -> packageName
    }

    fun canonicalSet(packages: Collection<String>): Set<String> =
        packages.mapTo(HashSet()) { canonical(it) }

    /** 上报来源包 [sourcePackage] 是否属于 [targetPackages]。 */
    fun matches(targetPackages: Collection<String>, sourcePackage: String): Boolean {
        if (targetPackages.isEmpty()) return false
        val source = canonical(sourcePackage)
        return targetPackages.any { canonical(it) == source }
    }

    fun isReported(targetPackages: Collection<String>, reportedPackages: Collection<String>): Boolean {
        if (targetPackages.isEmpty()) return false
        val targets = canonicalSet(targetPackages)
        return reportedPackages.any { canonical(it) in targets }
    }

    /** 作用域是否已覆盖全部目标包（`system` 与 `android` 等价）。 */
    fun isScopeGranted(targetPackages: Collection<String>, grantedScope: Collection<String>): Boolean {
        if (targetPackages.isEmpty()) return true
        val granted = canonicalSet(grantedScope)
        return targetPackages.all { canonical(it) in granted }
    }

    /** 尚未授权、且需要向框架申请的包名；system_server 统一使用框架侧包名 `android`。 */
    fun missingScopePackages(
        targetPackages: Collection<String>,
        grantedScope: Collection<String>,
    ): List<String> {
        val granted = canonicalSet(grantedScope)
        return targetPackages
            .filter { it.isNotEmpty() && canonical(it) !in granted }
            .map { if (canonical(it) == SYSTEM) ANDROID else it }
            .distinct()
    }
}

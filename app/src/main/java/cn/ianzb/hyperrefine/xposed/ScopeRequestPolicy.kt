package cn.ianzb.hyperrefine.xposed

import cn.ianzb.hyperrefine.hook.status.HookStatusTargets

/**
 * 作用域申请结果：[ok] 仅在请求的包全部确认已授权时为 true；
 * 部分授权时 [ok] 为 false、[missingPackages] 列出仍未授权的包（system 映射为 android）且 [errorMessage] 为空；
 * 显式失败时 [errorMessage] 为失败原因。
 */
data class ScopeRequestResult(
    val ok: Boolean,
    val missingPackages: List<String> = emptyList(),
    val errorMessage: String? = null,
)

/** 用当前实际已授权作用域与框架回调批准列表核对 [requestedPackages]，计算仍未授权项。 */
internal fun evaluateScopeRequest(
    requestedPackages: List<String>,
    grantedScope: Collection<String>,
    approvedPackages: Collection<String> = emptyList(),
): ScopeRequestResult {
    val grantedCanonical = HookStatusTargets.canonicalSet(grantedScope) +
        HookStatusTargets.canonicalSet(approvedPackages)
    val remaining = requestedPackages
        .filter { it.isNotBlank() }
        .filter { HookStatusTargets.canonical(it) !in grantedCanonical }
        .map { packageName ->
            if (HookStatusTargets.canonical(packageName) == "system") "android" else packageName
        }
        .distinct()
    return ScopeRequestResult(ok = remaining.isEmpty(), missingPackages = remaining)
}

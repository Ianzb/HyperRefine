package cn.ianzb.hyperrefine.hook.mms

/**
 * PendingIntent 工厂方法解析策略（纯 JVM）。
 *
 * 广播 / 服务四参重载是短信验证码复制的必需入口；Activity 四参与带 Bundle 五参
 * 仅在当前系统版本存在时挂载，避免可选重载缺失导致整组初始化失败。
 */
object VerificationCodeFactoryPolicy {
    data class FactorySpec(
        val name: String,
        val strict: Boolean,
        val withBundle: Boolean,
        val required: Boolean,
    )

    data class ResolvedFactory<T : Any>(
        val spec: FactorySpec,
        val method: T,
    )

    val FACTORY_SPECS: List<FactorySpec> = listOf(
        FactorySpec("getBroadcast", strict = true, withBundle = false, required = true),
        FactorySpec("getService", strict = true, withBundle = false, required = true),
        FactorySpec("getActivity", strict = false, withBundle = false, required = false),
        FactorySpec("getActivity", strict = false, withBundle = true, required = false),
    )

    fun <T : Any> resolveFactories(resolveMethod: (FactorySpec) -> T?): List<ResolvedFactory<T>> {
        val resolved = ArrayList<ResolvedFactory<T>>(FACTORY_SPECS.size)
        for (spec in FACTORY_SPECS) {
            val method = resolveMethod(spec)
            if (method == null) {
                check(!spec.required) {
                    "missing required PendingIntent.${spec.name}${if (spec.withBundle) "(..., Bundle)" else ""} signature"
                }
                continue
            }
            resolved += ResolvedFactory(spec, method)
        }
        return resolved
    }

    fun skippedOptionalSpecs(
        resolved: List<ResolvedFactory<*>>,
    ): List<FactorySpec> {
        val present = resolved.mapTo(HashSet()) { it.spec }
        return FACTORY_SPECS.filter { !it.required && it !in present }
    }

    /**
     * 顺序安装全部工厂 Hook；任一安装失败时逆序回滚已安装项，且不掩盖原始异常。
     * 回滚失败作为 suppressed 附加到原始异常，保证初始化整体失败、不残留部分 Hook。
     */
    fun <T : Any, H : Any> installAtomically(
        resolved: List<ResolvedFactory<T>>,
        install: (ResolvedFactory<T>) -> H,
        rollback: (H) -> Unit,
    ) {
        val installed = ArrayList<H>(resolved.size)
        try {
            for (factory in resolved) {
                installed += install(factory)
            }
        } catch (failure: Throwable) {
            for (index in installed.indices.reversed()) {
                try {
                    rollback(installed[index])
                } catch (rollbackFailure: Throwable) {
                    failure.addSuppressed(rollbackFailure)
                }
            }
            throw failure
        }
    }
}

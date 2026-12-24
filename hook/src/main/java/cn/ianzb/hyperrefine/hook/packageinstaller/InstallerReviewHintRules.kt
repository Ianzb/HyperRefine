package cn.ianzb.hyperrefine.hook.packageinstaller

/**
 * 审核提示工厂的准入规则：只做返回类型与调用数量边界检查，空值安全完全交给
 * [InstallerReviewHintProof] 基于真实 DEX 字节码的寄存器级证明。任何证明失败都拒绝
 * 挂载该工厂，宿主原生审核提示保持不变。
 */
internal class InstallerReviewHintRules(
    private val index: InstallerDexIndex,
    private val proof: (String, (String) -> List<String>) -> InstallerReviewHintProof.Result,
) {
    constructor(index: InstallerDexIndex, proof: InstallerReviewHintProof) : this(index, proof::prove)

    data class Rejected(val method: InstallerMethod, val reason: String)

    data class Selection(
        val accepted: List<InstallerMethod>,
        val rejected: List<Rejected>,
    )

    fun select(builders: List<InstallerMethod>): Selection {
        val accepted = ArrayList<InstallerMethod>(builders.size)
        val rejected = ArrayList<Rejected>()
        for (builder in builders.distinctBy { it.descriptor }) {
            val reason = rejectionReason(builder)
            if (reason == null) accepted += builder else rejected += Rejected(builder, reason)
        }
        return Selection(accepted, rejected)
    }

    private fun rejectionReason(factory: InstallerMethod): String? {
        if (factory.returnType in PRIMITIVES || factory.returnType == "void") return "invalid_return_type"
        val consumers = index.callers(factory.descriptor).distinctBy { it.descriptor }
        if (consumers.isEmpty()) return "no_consumers"
        if (consumers.size > MAX_CONSUMERS) return "too_many_consumers"
        val result = proof(factory.descriptor) { descriptor ->
            index.callers(descriptor).map { it.descriptor }
        }
        return if (result.proven) null else result.reason
    }

    private companion object {
        private const val MAX_CONSUMERS = 32
        private val PRIMITIVES = setOf(
            "boolean", "byte", "short", "char", "int", "long", "float", "double",
        )
    }
}

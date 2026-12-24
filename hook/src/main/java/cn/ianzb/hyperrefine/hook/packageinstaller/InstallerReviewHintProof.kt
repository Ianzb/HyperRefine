package cn.ianzb.hyperrefine.hook.packageinstaller

/**
 * 审核提示工厂的空值安全证明：解析目标 APK 的真实 DEX 字节码，按寄存器与分支跟踪
 * 工厂返回的引用。只有当每个调用点都先对该引用做空值判断、且判空后的非空分支才可
 * 使用或返回给同样安全的调用方时，才允许 Hook 该工厂并返回 null；任何缺失、歧义、
 * 反射式逃逸或超出预算的调用关系都按不兼容处理，保留宿主原生提示。
 */
internal class InstallerReviewHintProof(
    private val codeSource: (String) -> InstallerNullReturnProof.Code?,
) {
    constructor(source: String) : this(apkCodeSource(source))

    data class Result(val proven: Boolean, val reason: String)

    private val results = mutableMapOf<String, Result>()

    @Synchronized
    fun prove(producer: String, callers: (String) -> List<String>): Result {
        results[producer]?.let { return it }
        val result = try {
            analyze(producer, callers)
        } catch (_: Throwable) {
            Result(false, "analysis_failed")
        }
        results[producer] = result
        return result
    }

    private fun analyze(root: String, callers: (String) -> List<String>): Result {
        if (!validDescriptor(root)) return Result(false, "invalid_factory_descriptor")
        val queue = ArrayDeque<Pair<String, Int>>()
        queue.addLast(root to 0)
        val visitedProducers = mutableSetOf<String>()
        val analyzedPairs = mutableSetOf<Pair<String, String>>()
        var analyses = 0
        while (queue.isNotEmpty()) {
            val (producer, depth) = queue.removeFirst()
            if (!visitedProducers.add(producer)) continue
            if (depth > MAX_ESCAPE_DEPTH) return Result(false, "escape_depth_exceeded")
            val consumers = callers(producer).asSequence()
                .distinct()
                .sorted()
                .toList()
            if (consumers.isEmpty()) return Result(false, "no_consumers")
            if (consumers.size > MAX_CONSUMERS) return Result(false, "too_many_consumers")
            for (consumer in consumers) {
                if (!validDescriptor(consumer)) return Result(false, "invalid_consumer_descriptor")
                if (!analyzedPairs.add(consumer to producer)) continue
                if (++analyses > MAX_METHOD_ANALYSES) return Result(false, "method_budget_exceeded")
                val code = try {
                    codeSource(consumer)
                } catch (_: Throwable) {
                    null
                } ?: return Result(false, "consumer_code_unavailable")
                if (code.tries.isNotEmpty()) return Result(false, "consumer_has_try")
                val instructions = try {
                    InstallerNullReturnProof.decode(code)
                } catch (_: Throwable) {
                    return Result(false, "consumer_decode_failed")
                }
                val outcome = analyzeMethod(code, instructions, setOf(producer))
                if (outcome.reason != null) return Result(false, outcome.reason)
                if (outcome.escapedNullable) {
                    if (!returnsReference(consumer)) return Result(false, "primitive_escape")
                    if (depth + 1 > MAX_ESCAPE_DEPTH) return Result(false, "escape_depth_exceeded")
                    queue.addLast(consumer to (depth + 1))
                }
            }
        }
        return Result(true, "proven")
    }

    private data class Outcome(val escapedNullable: Boolean, val reason: String? = null)

    private class FlowRejected(val reason: String) : IllegalStateException(reason)

    private class FlowState(val regs: ByteArray, var pending: Boolean) {
        fun copy(): FlowState = FlowState(regs.copyOf(), pending)
    }

    private fun analyzeMethod(
        code: InstallerNullReturnProof.Code,
        all: Map<Int, InstallerNullReturnProof.Insn>,
        producers: Set<String>,
    ): Outcome {
        if (all.isEmpty()) return Outcome(false, "empty_method")
        val executable = all.filterValues { !it.payload }
        if (executable.isEmpty()) return Outcome(false, "empty_method")
        for (insn in executable.values) {
            if (insn.operands.any { it !in 0 until code.registers }) {
                return Outcome(false, "register_out_of_range")
            }
            if (insn.next.isEmpty() && insn.opcode !in TERMINATORS && insn.opcode !in 0x0e..0x10) {
                return Outcome(false, "missing_fallthrough")
            }
            if (insn.next.any { it !in executable }) return Outcome(false, "flow_target_out_of_bounds")
            if (insn.opcode in 0x6e..0x72 || insn.opcode in 0x74..0x78) {
                if (insn.methodDescriptor == null) return Outcome(false, "missing_method_descriptor")
            }
        }
        if (!executable.containsKey(0)) return Outcome(false, "missing_entry")
        val states = HashMap<Int, FlowState>()
        val queued = HashSet<Int>()
        val queue = ArrayDeque<Int>()
        fun enqueue(address: Int, incoming: FlowState) {
            if (address !in executable) throw FlowRejected("flow_target_out_of_bounds")
            val old = states[address]
            if (old == null) {
                states[address] = incoming.copy()
                if (queued.add(address)) queue.addLast(address)
                return
            }
            var changed = false
            for (i in old.regs.indices) {
                val merged = joinState(old.regs[i], incoming.regs[i])
                if (merged != old.regs[i]) {
                    old.regs[i] = merged
                    changed = true
                }
            }
            if (incoming.pending && !old.pending) {
                old.pending = true
                changed = true
            }
            if (changed && queued.add(address)) queue.addLast(address)
        }
        var escapedNullable = false
        var iterations = 0
        try {
            enqueue(0, FlowState(ByteArray(code.registers) { CLEAN }, false))
            while (queue.isNotEmpty()) {
                if (++iterations > MAX_FLOW_ITERATIONS) return Outcome(false, "flow_budget_exceeded")
                val address = queue.removeFirst()
                queued.remove(address)
                val instruction = executable.getValue(address)
                val state = states.getValue(address)
                val regs = state.regs.copyOf()
                var pending = state.pending
                val opcode = instruction.opcode
                if (opcode in 0x6e..0x72 || opcode in 0x74..0x78) {
                    for (r in instruction.operands) {
                        val s = regs[r]
                        if (s != CLEAN && s != NONNULL) throw FlowRejected("unchecked_use")
                    }
                    pending = instruction.methodDescriptor in producers
                } else if (opcode == 0x0c) {
                    val dest = instruction.dest ?: throw FlowRejected("move_result_destination")
                    if (dest !in regs.indices) throw FlowRejected("register_out_of_range")
                    regs[dest] = if (pending) MAYBE else CLEAN
                    pending = false
                } else if (opcode == 0x0a || opcode == 0x0b) {
                    val dest = instruction.dest ?: throw FlowRejected("move_result_destination")
                    if (dest !in regs.indices) throw FlowRejected("register_out_of_range")
                    regs[dest] = CLEAN
                    pending = false
                } else if (opcode == 0x07 || opcode == 0x08 || opcode == 0x09) {
                    val dest = instruction.dest ?: throw FlowRejected("move_destination")
                    val source = instruction.source ?: throw FlowRejected("move_source")
                    if (dest !in regs.indices || source !in regs.indices) {
                        throw FlowRejected("register_out_of_range")
                    }
                    regs[dest] = regs[source]
                    pending = false
                } else if (opcode == 0x1f) {
                    pending = false
                } else if (opcode == 0x38 || opcode == 0x39) {
                    val reg = instruction.operands.firstOrNull() ?: throw FlowRejected("null_branch_register")
                    if (instruction.next.size != 2) throw FlowRejected("null_branch_shape")
                    val taken = instruction.next[0]
                    val fallthrough = instruction.next[1]
                    val current = regs[reg]
                    when (current) {
                        CLEAN -> {
                            val nextState = FlowState(regs, false)
                            enqueue(taken, nextState)
                            enqueue(fallthrough, nextState.copy())
                        }
                        NONNULL -> {
                            val nextState = FlowState(regs, false)
                            if (opcode == 0x38) enqueue(fallthrough, nextState) else enqueue(taken, nextState)
                        }
                        NULL -> {
                            val nextState = FlowState(regs, false)
                            if (opcode == 0x38) enqueue(taken, nextState) else enqueue(fallthrough, nextState)
                        }
                        else -> {
                            val nullRegs = regs.copyOf().also { it[reg] = NULL }
                            val nonnullRegs = regs.copyOf().also { it[reg] = NONNULL }
                            if (opcode == 0x38) {
                                enqueue(taken, FlowState(nullRegs, false))
                                enqueue(fallthrough, FlowState(nonnullRegs, false))
                            } else {
                                enqueue(taken, FlowState(nonnullRegs, false))
                                enqueue(fallthrough, FlowState(nullRegs, false))
                            }
                        }
                    }
                    continue
                } else if (opcode == 0x11) {
                    val reg = instruction.operands.firstOrNull() ?: instruction.source
                        ?: throw FlowRejected("return_register")
                    if (reg !in regs.indices) throw FlowRejected("register_out_of_range")
                    if (regs[reg] != NONNULL) escapedNullable = true
                    pending = false
                    continue
                } else {
                    val destination = instruction.dest
                    val readModify = opcode in 0xb0..0xcf
                    val read = ArrayList<Int>(instruction.operands.size)
                    instruction.operands.forEachIndexed { index, reg ->
                        if (!readModify && destination != null && index == 0) return@forEachIndexed
                        read += reg
                    }
                    for (reg in read) {
                        if (reg !in regs.indices) throw FlowRejected("register_out_of_range")
                        if (regs[reg] != CLEAN) throw FlowRejected("unchecked_or_unsupported_use")
                    }
                    if (destination != null) {
                        if (destination !in regs.indices) throw FlowRejected("register_out_of_range")
                        regs[destination] = CLEAN
                        if (instruction.wide) {
                            if (destination + 1 !in regs.indices) throw FlowRejected("register_out_of_range")
                            regs[destination + 1] = CLEAN
                        }
                    }
                    pending = false
                }
                val nextState = FlowState(regs, pending)
                instruction.next.forEachIndexed { index, target ->
                    enqueue(target, if (index == 0) nextState else nextState.copy())
                }
            }
        } catch (failure: FlowRejected) {
            return Outcome(false, failure.reason)
        }
        return Outcome(escapedNullable, null)
    }

    private fun joinState(left: Byte, right: Byte): Byte = when {
        left == right -> left
        left == CLEAN || right == CLEAN -> MAYBE
        left == NONNULL && right == NONNULL -> NONNULL
        else -> MAYBE
    }

    private fun returnsReference(descriptor: String): Boolean {
        val returnType = descriptor.substringAfterLast(')')
        if (returnType.isEmpty()) return false
        if (returnType.startsWith("[")) return true
        if (returnType.startsWith("L")) return returnType.endsWith(";")
        return false
    }

    private fun validDescriptor(descriptor: String): Boolean =
        descriptor.length in 5..1_024 && descriptor.startsWith('L') && ";->" in descriptor &&
            descriptor.contains(")")

    private companion object {
        private const val CLEAN: Byte = 0
        private const val NONNULL: Byte = 1
        private const val MAYBE: Byte = 2
        private const val NULL: Byte = 3
        private const val MAX_CONSUMERS = 32
        private const val MAX_METHOD_ANALYSES = 64
        private const val MAX_ESCAPE_DEPTH = 8
        private const val MAX_FLOW_ITERATIONS = 131_072
        private val TERMINATORS = setOf(0x0e, 0x0f, 0x10, 0x11, 0x27, 0x28, 0x29, 0x2a)

        private fun apkCodeSource(source: String): (String) -> InstallerNullReturnProof.Code? {
            val reader = InstallerNullReturnProof(source)
            val cache = mutableMapOf<String, InstallerNullReturnProof.Code?>()
            return { descriptor ->
                synchronized(cache) {
                    if (cache.containsKey(descriptor)) {
                        cache[descriptor]
                    } else {
                        reader.selectedCode(descriptor).also { cache[descriptor] = it }
                    }
                }
            }
        }
    }
}

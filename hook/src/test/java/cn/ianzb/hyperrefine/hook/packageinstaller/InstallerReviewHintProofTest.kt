package cn.ianzb.hyperrefine.hook.packageinstaller

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallerReviewHintProofTest {

    @Test
    fun acceptsOnlyWhenNullCheckTargetsFactoryRegisterBeforeListAdd() {
        val code = Asm()
            .invokeDirect(0, BUILDER_INDEX)
            .moveResultObject(0)
            .ifEqz(0, "skip")
            .invokeInterface(listOf(1, 0), LIST_ADD_INDEX)
            .label("skip")
            .returnVoid()
        val result = prove(PRODUCER, mapOf(OUTER to code.code()), callers(PRODUCER to listOf(OUTER)))
        assertTrue(result.proven)
    }

    @Test
    fun rejectsNullBranchInstructionThatChecksAnotherRegister() {
        val code = Asm()
            .invokeDirect(0, BUILDER_INDEX)
            .moveResultObject(0)
            .const4(1, 0)
            .ifEqz(1, "skip")
            .invokeInterface(listOf(2, 0), LIST_ADD_INDEX)
            .label("skip")
            .returnVoid()
        val result = prove(PRODUCER, mapOf(OUTER to code.code()), callers(PRODUCER to listOf(OUTER)))
        assertFalse(result.proven)
        assertEquals("unchecked_use", result.reason)
    }

    @Test
    fun rejectsUseBeforeNullCheckEvenWhenMethodContainsNullBranch() {
        val code = Asm()
            .invokeDirect(0, BUILDER_INDEX)
            .moveResultObject(0)
            .invokeInterface(listOf(1, 0), LIST_ADD_INDEX)
            .ifEqz(0, "skip")
            .label("skip")
            .returnVoid()
        val result = prove(PRODUCER, mapOf(OUTER to code.code()), callers(PRODUCER to listOf(OUTER)))
        assertFalse(result.proven)
        assertEquals("unchecked_use", result.reason)
    }

    @Test
    fun rejectsTaintedUseOnNullBranch() {
        val code = Asm()
            .invokeDirect(0, BUILDER_INDEX)
            .moveResultObject(0)
            .ifEqz(0, "nullBranch")
            .returnVoid()
            .label("nullBranch")
            .invokeInterface(listOf(1, 0), LIST_ADD_INDEX)
            .returnVoid()
        val result = prove(PRODUCER, mapOf(OUTER to code.code()), callers(PRODUCER to listOf(OUTER)))
        assertFalse(result.proven)
        assertEquals("unchecked_use", result.reason)
    }

    @Test
    fun propagatesNullableReturnToNextCallerAndRequiresCheckThere() {
        val choose = Asm()
            .invokeDirect(0, BUILDER_INDEX)
            .moveResultObject(0)
            .returnObject(0)
        val unsafeOuter = Asm()
            .invokeVirtual(1, CHOOSE_INDEX)
            .moveResultObject(0)
            .invokeInterface(listOf(2, 0), LIST_ADD_INDEX)
            .returnVoid()
        val unsafe = prove(
            PRODUCER,
            mapOf(CHOOSE to choose.code(), OUTER to unsafeOuter.code()),
            callers(PRODUCER to listOf(CHOOSE), CHOOSE to listOf(OUTER)),
        )
        assertFalse(unsafe.proven)
        assertEquals("unchecked_use", unsafe.reason)

        val safeOuter = Asm()
            .invokeVirtual(1, CHOOSE_INDEX)
            .moveResultObject(0)
            .ifEqz(0, "skip")
            .invokeInterface(listOf(2, 0), LIST_ADD_INDEX)
            .label("skip")
            .returnVoid()
        val safe = prove(
            PRODUCER,
            mapOf(CHOOSE to choose.code(), OUTER to safeOuter.code()),
            callers(PRODUCER to listOf(CHOOSE), CHOOSE to listOf(OUTER)),
        )
        assertTrue(safe.proven)
    }

    @Test
    fun followsRegisterMovesAndRejectsUnmovedUse() {
        val code = Asm()
            .invokeDirect(0, BUILDER_INDEX)
            .moveResultObject(0)
            .moveObject(2, 0)
            .ifEqz(2, "skip")
            .invokeInterface(listOf(1, 2), LIST_ADD_INDEX)
            .label("skip")
            .returnVoid()
        assertTrue(prove(PRODUCER, mapOf(OUTER to code.code()), callers(PRODUCER to listOf(OUTER))).proven)

        val staleAlias = Asm()
            .invokeDirect(0, BUILDER_INDEX)
            .moveResultObject(0)
            .moveObject(2, 0)
            .ifEqz(2, "skip")
            .invokeInterface(listOf(1, 0), LIST_ADD_INDEX)
            .label("skip")
            .returnVoid()
        val result = prove(
            PRODUCER,
            mapOf(OUTER to staleAlias.code()),
            callers(PRODUCER to listOf(OUTER)),
        )
        assertFalse(result.proven)
        assertEquals("unchecked_use", result.reason)
    }

    @Test
    fun rejectsConservativeJoinWhenOneBranchOverwritesRegister() {
        val code = Asm()
            .invokeDirect(0, BUILDER_INDEX)
            .moveResultObject(0)
            .const4(1, 0)
            .ifEqz(1, "join")
            .const4(0, 0)
            .label("join")
            .invokeInterface(listOf(2, 0), LIST_ADD_INDEX)
            .returnVoid()
        val result = prove(PRODUCER, mapOf(OUTER to code.code()), callers(PRODUCER to listOf(OUTER)))
        assertFalse(result.proven)
        assertEquals("unchecked_use", result.reason)
    }

    @Test
    fun requiresOuterNullCheckForEveryReferenceReturningCaller() {
        val choose = Asm()
            .invokeDirect(0, BUILDER_INDEX)
            .moveResultObject(0)
            .ifEqz(0, "fallback")
            .returnObject(0)
            .label("fallback")
            .const4(0, 0)
            .returnObject(0)
        val unsafeOuter = Asm()
            .invokeVirtual(1, CHOOSE_INDEX)
            .moveResultObject(0)
            .invokeInterface(listOf(2, 0), LIST_ADD_INDEX)
            .returnVoid()
        val rejected = prove(
            PRODUCER,
            mapOf(CHOOSE to choose.code(), OUTER to unsafeOuter.code()),
            callers(PRODUCER to listOf(CHOOSE), CHOOSE to listOf(OUTER)),
        )
        assertFalse(rejected.proven)
        assertEquals("unchecked_use", rejected.reason)

        val safeOuter = Asm()
            .invokeVirtual(1, CHOOSE_INDEX)
            .moveResultObject(0)
            .ifEqz(0, "skip")
            .invokeInterface(listOf(2, 0), LIST_ADD_INDEX)
            .label("skip")
            .returnVoid()
        assertTrue(
            prove(
                PRODUCER,
                mapOf(CHOOSE to choose.code(), OUTER to safeOuter.code()),
                callers(PRODUCER to listOf(CHOOSE), CHOOSE to listOf(OUTER)),
            ).proven
        )
    }

    @Test
    fun rejectsNullableReturnWhenOuterCallerIsMissingOrPrimitive() {
        val choose = Asm()
            .invokeDirect(0, BUILDER_INDEX)
            .moveResultObject(0)
            .returnObject(0)
        val missing = prove(
            PRODUCER,
            mapOf(CHOOSE to choose.code()),
            callers(PRODUCER to listOf(CHOOSE), CHOOSE to emptyList()),
        )
        assertFalse(missing.proven)
        assertEquals("no_consumers", missing.reason)

        val voidConsumer = "Lfixture/Owner;->voidConsumer()V"
        val primitive = Asm()
            .invokeDirect(0, BUILDER_INDEX)
            .moveResultObject(0)
            .returnObject(0)
        val result = prove(
            PRODUCER,
            mapOf(voidConsumer to primitive.code()),
            callers(PRODUCER to listOf(voidConsumer)),
        )
        assertFalse(result.proven)
        assertEquals("primitive_escape", result.reason)
    }

    @Test
    fun failsClosedOnTryCatchMissingCodeAndMalformedBytecode() {
        val code = Asm()
            .invokeDirect(0, BUILDER_INDEX)
            .moveResultObject(0)
            .ifEqz(0, "skip")
            .label("skip")
            .returnVoid()
        val resultWithTry = InstallerReviewHintProof { descriptor ->
            if (descriptor == OUTER) {
                code.code().copy(tries = listOf(InstallerNullReturnProof.TryRange(0, 3, emptyList())))
            } else null
        }.prove(PRODUCER) { descriptor ->
            if (descriptor == PRODUCER) listOf(OUTER) else emptyList()
        }
        assertFalse(resultWithTry.proven)
        assertEquals("consumer_has_try", resultWithTry.reason)

        val missing = InstallerReviewHintProof { null }.prove(PRODUCER) { descriptor ->
            if (descriptor == PRODUCER) listOf(OUTER) else emptyList()
        }
        assertFalse(missing.proven)
        assertEquals("consumer_code_unavailable", missing.reason)

        val malformed = Asm()
            .invokeDirect(0, BUILDER_INDEX)
            .moveResultObject(0)
            .raw(0x00e3)
        val bad = prove(PRODUCER, mapOf(OUTER to malformed.code()), callers(PRODUCER to listOf(OUTER)))
        assertFalse(bad.proven)
        assertEquals("consumer_decode_failed", bad.reason)
    }

    @Test
    fun rejectsMissingCallersAndEnforcesConsumerBudget() {
        val code = Asm().returnVoid().code()
        val noCallers = prove(PRODUCER, mapOf(OUTER to code), callers())
        assertFalse(noCallers.proven)
        assertEquals("no_consumers", noCallers.reason)

        val many = (0 until 33).map { "Lfixture/Owner;->consumer$it()V" }
        val result = prove(
            PRODUCER,
            many.associateWith { code },
            callers(PRODUCER to many),
        )
        assertFalse(result.proven)
        assertEquals("too_many_consumers", result.reason)
    }

    private fun prove(
        producer: String,
        codes: Map<String, InstallerNullReturnProof.Code>,
        callers: Map<String, List<String>>,
    ): InstallerReviewHintProof.Result =
        InstallerReviewHintProof { codes[it] }.prove(producer) { callers[it].orEmpty() }

    private fun callers(vararg pairs: Pair<String, List<String>>): Map<String, List<String>> =
        pairs.toMap()

    private class Asm {
        private val units = ArrayList<Int>()
        private val labels = HashMap<String, Int>()
        private val pendingBranches = ArrayList<Triple<Int, Int, String>>()

        fun raw(vararg words: Int): Asm {
            words.forEach(units::add)
            return this
        }

        fun label(name: String): Asm {
            labels[name] = units.size
            return this
        }

        fun invokeDirect(receiver: Int, methodIndex: Int): Asm =
            invoke(0x70, listOf(receiver), methodIndex)

        fun invokeVirtual(receiver: Int, methodIndex: Int): Asm =
            invoke(0x6e, listOf(receiver), methodIndex)

        fun invokeInterface(registers: List<Int>, methodIndex: Int): Asm =
            invoke(0x72, registers, methodIndex)

        private fun invoke(opcode: Int, registers: List<Int>, methodIndex: Int): Asm {
            require(registers.size in 1..5)
            var list = 0
            registers.take(4).forEachIndexed { index, reg -> list = list or ((reg and 15) shl (index * 4)) }
            val fifth = registers.getOrElse(4) { 0 }
            units += ((registers.size shl 12) or ((fifth and 15) shl 8) or opcode)
            units += methodIndex
            units += list
            return this
        }

        fun moveResultObject(register: Int): Asm = raw((register shl 8) or 0x0c)

        fun moveObject(destination: Int, source: Int): Asm =
            raw(((source and 15) shl 12) or ((destination and 15) shl 8) or 0x07)

        fun const4(register: Int, value: Int): Asm =
            raw(((value and 15) shl 12) or ((register and 15) shl 8) or 0x12)

        fun ifEqz(register: Int, target: String): Asm {
            val address = units.size
            units += ((register and 255) shl 8) or 0x38
            units += 0
            pendingBranches += Triple(address, address + 1, target)
            return this
        }

        fun returnObject(register: Int): Asm = raw((register and 255) shl 8 or 0x11)

        fun returnVoid(): Asm = raw(0x0e)

        fun code(): InstallerNullReturnProof.Code {
            pendingBranches.forEach { (address, operandAt, target) ->
                val offset = (labels[target] ?: error("unknown label $target")) - address
                units[operandAt] = offset and 0xffff
            }
            return InstallerNullReturnProof.Code(
                units = units.toIntArray(),
                registers = 4,
                tries = emptyList(),
                strings = 0,
                types = 0,
                fields = 0,
                methods = METHODS.size,
                methodResolver = { METHODS[it] },
            )
        }
    }

    private companion object {
        private const val PRODUCER = "Lfixture/Owner;->builder()Lfixture/View;"
        private const val CHOOSE = "Lfixture/Owner;->choose()Lfixture/View;"
        private const val OUTER = "Lfixture/Owner;->outer()V"
        private const val LIST_ADD = "Ljava/util/List;->add(Ljava/lang/Object;)Z"
        private const val OTHER = "Ljava/util/List;->size()I"
        private val METHODS = listOf(PRODUCER, CHOOSE, OUTER, LIST_ADD, OTHER)
        private const val BUILDER_INDEX = 0
        private const val CHOOSE_INDEX = 1
        private const val LIST_ADD_INDEX = 3
    }
}

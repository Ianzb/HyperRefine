package cn.ianzb.hyperrefine.hook.packageinstaller

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallerReviewHintRulesTest {

    @Test
    fun acceptsBuilderOnlyWhenBytecodeProofSucceeds() {
        val fixture = fixture()
        val seenCallers = mutableListOf<String>()
        val selection = InstallerReviewHintRules(fixture.index) { producer, callers ->
            assertEquals(fixture.review.descriptor, producer)
            seenCallers += callers(fixture.choose.descriptor).map { it }
            InstallerReviewHintProof.Result(true, "proven")
        }.select(listOf(fixture.review))
        assertEquals(listOf(fixture.review.descriptor), selection.accepted.map { it.descriptor })
        assertTrue(selection.rejected.isEmpty())
        assertEquals(listOf(fixture.outer.descriptor), seenCallers)
    }

    @Test
    fun rejectsProofFailureWithItsReason() {
        val fixture = fixture()
        val selection = InstallerReviewHintRules(fixture.index) { _, _ ->
            InstallerReviewHintProof.Result(false, "unchecked_use")
        }.select(listOf(fixture.review))
        assertTrue(selection.accepted.isEmpty())
        assertEquals("unchecked_use", selection.rejected.single().reason)
    }

    @Test
    fun rejectsBuilderWithoutCallersBeforeProof() {
        val fixture = fixture()
        val orphan = method(OWNER, "orphan", VIEW)
        var invoked = false
        val selection = InstallerReviewHintRules(fixture.index.addMethod(orphan)) { _, _ ->
            invoked = true
            InstallerReviewHintProof.Result(true, "proven")
        }.select(listOf(orphan))
        assertTrue(selection.accepted.isEmpty())
        assertEquals("no_consumers", selection.rejected.single().reason)
        assertTrue(!invoked)
    }

    @Test
    fun rejectsPrimitiveReturnBeforeProof() {
        val fixture = fixture()
        val invalid = method(OWNER, "primitive", "int")
        val selection = InstallerReviewHintRules(fixture.index.addMethod(invalid)) { _, _ ->
            InstallerReviewHintProof.Result(true, "proven")
        }.select(listOf(invalid))
        assertTrue(selection.accepted.isEmpty())
        assertEquals("invalid_return_type", selection.rejected.single().reason)
    }

    @Test
    fun rejectsOversizedConsumerSetBeforeProof() {
        val fixture = fixture()
        var index = fixture.index
        repeat(33) { i ->
            index = index.addMethod(
                method(OWNER, "extra$i", BASE, calls = listOf(fixture.review.descriptor))
            )
        }
        val selection = InstallerReviewHintRules(index) { _, _ ->
            InstallerReviewHintProof.Result(true, "proven")
        }.select(listOf(fixture.review))
        assertTrue(selection.accepted.isEmpty())
        assertEquals("too_many_consumers", selection.rejected.single().reason)
    }

    @Test
    fun selectsOnlyBuildersPassingProof() {
        val fixture = fixture()
        val unsafe = method(OWNER, "O", BASE, calls = listOf(CONSTRUCTOR_DESCRIPTOR))
        val caller = method(OWNER, "direct", "void", calls = listOf(unsafe.descriptor))
        val index = fixture.index.addMethod(unsafe).addMethod(caller)
        val selection = InstallerReviewHintRules(index) { producer, _ ->
            if (producer == fixture.review.descriptor) {
                InstallerReviewHintProof.Result(true, "proven")
            } else {
                InstallerReviewHintProof.Result(false, "unchecked_use")
            }
        }.select(listOf(fixture.review, unsafe))
        assertEquals(listOf(fixture.review.descriptor), selection.accepted.map { it.descriptor })
        assertEquals("unchecked_use", selection.rejected.single().reason)
    }

    private data class Fixture(
        val index: Index,
        val review: InstallerMethod,
        val choose: InstallerMethod,
        val outer: InstallerMethod,
    )

    private fun fixture(): Fixture {
        val review = method(OWNER, "I", VIEW)
        val choose = method(OWNER, "choose", VIEW, calls = listOf(review.descriptor))
        val outer = method(OWNER, "outer", "void", calls = listOf(choose.descriptor))
        val methods = listOf(review, choose, outer)
        return Fixture(Index(methods, emptyList()), review, choose, outer)
    }

    private data class Index(
        val methods: List<InstallerMethod>,
        val classes: List<InstallerClass>,
    ) : InstallerDexIndex {
        override fun findMethods(query: InstallerMethodQuery): List<InstallerMethod> = methods.filter { method ->
            (query.owner == null || query.owner == method.owner) &&
                (query.returnType == null || query.returnType == method.returnType)
        }

        override fun method(descriptor: String): InstallerMethod? =
            methods.firstOrNull { it.descriptor == descriptor }

        override fun callers(descriptor: String): List<InstallerMethod> =
            methods.filter { descriptor in it.invokes }

        override fun clazz(name: String): InstallerClass? = classes.firstOrNull { it.name == name }

        override fun field(descriptor: String): InstallerField? = null

        fun addMethod(method: InstallerMethod): Index = copy(methods = methods + method)
    }

    private companion object {
        private const val VIEW = "com.miui.packageInstaller.ui.listcomponets.FullSafeInstallHintViewObject"
        private const val BASE = "m6.b"
        private const val OWNER = "v5.e"
        private val CONSTRUCTOR_DESCRIPTOR = descriptor(VIEW, "<init>", "void")

        private fun dex(type: String): String =
            if (type == "void") "V" else if (type in setOf("int", "long", "boolean")) {
                when (type) {
                    "int" -> "I"
                    "long" -> "J"
                    else -> "Z"
                }
            } else "L${type.replace('.', '/')};"

        private fun descriptor(
            owner: String,
            name: String,
            result: String,
            params: List<String> = emptyList(),
        ): String = "${dex(owner)}->$name(${params.joinToString("") { dex(it) }})${dex(result)}"

        private fun method(
            owner: String,
            name: String,
            result: String,
            params: List<String> = emptyList(),
            calls: List<String> = emptyList(),
        ): InstallerMethod = InstallerMethod(
            descriptor = descriptor(owner, name, result, params),
            owner = owner,
            name = name,
            returnType = result,
            parameterTypes = params,
            isStatic = false,
            invokes = calls,
        )
    }
}

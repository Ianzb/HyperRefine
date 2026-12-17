package cn.ianzb.hyperrefine.hook.packageinstaller

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import org.luckypray.dexkit.DexKitBridge
import org.luckypray.dexkit.result.FieldData
import org.luckypray.dexkit.result.FieldUsingType
import org.luckypray.dexkit.result.MethodData
import org.luckypray.dexkit.result.MethodDataList
import org.luckypray.dexkit.result.UsingFieldData
import java.lang.reflect.Constructor
import java.lang.reflect.Field
import java.lang.reflect.InvocationTargetException

/** Runs the production converter with actual DexKit result types. Lazy values are fixtures, not JNI results. */
class InstallerAdapterMaterializationTest {
    @Test fun emptyReferenceCannotHideLaterStaticDefinition() {
        val f = Fixture()
        val empty = f.convert(f.method(0))
        assertFalse(empty.isStatic)
        val full = f.method(1, modifiers = 8, code = listOf(0x12, 0x11))
        val complete = f.convert(full)
        assertTrue(complete.isStatic)
        assertEquals(listOf(0x12, 0x11), complete.opcodes)
        assertSame(complete, f.convert(f.method(0)))
    }

    @Test fun definitionFirstCannotBeDowngradedByReference() {
        val f = Fixture()
        val definition = f.convert(f.method(1, code = listOf(0x12, 0x11)))
        assertSame(definition, f.convert(f.method(0)))
    }

    @Test fun conflictingCompleteSnapshotsFailInsteadOfMerging() {
        val f = Fixture()
        f.convert(f.method(1, code = listOf(0x12, 0x11)))
        val error = assertThrows(InstallerMatchException::class.java) {
            f.convert(f.method(2, code = listOf(0x54, 0x11)))
        }
        assertEquals("dex_index.metadata_conflict", error.role)
        assertEquals(2, error.candidateCount)
    }

    @Test fun repeatedRelationsAreExistenceSetsButOpcodeOrderIsRetained() {
        val f = Fixture()
        val value = f.method(1, code = listOf(0x54, 0x54, 0x11))
        val child = f.method(0, descriptor = "Lfixture/Api;->read()Ljava/lang/String;", prime = false)
        f.lazy(value, "invokes", MethodDataList(listOf(child, child)))
        val field = f.field("Lfixture/Owner;->title:Ljava/lang/String;")
        f.lazy(value, "usingFields", listOf(UsingFieldData(field, FieldUsingType.Read), UsingFieldData(field, FieldUsingType.Read),
            UsingFieldData(field, FieldUsingType.Write), UsingFieldData(field, FieldUsingType.Write)))
        val dto = f.convert(value)
        assertEquals(listOf(child.descriptor), dto.invokes)
        assertEquals(listOf(field.descriptor), dto.readFields)
        assertEquals(listOf(field.descriptor), dto.writtenFields)
        assertEquals(listOf(0x54, 0x54, 0x11), dto.opcodes)
        // The child's uninitialized lazy metadata would call JNI if conversion recursively visited it.
    }

    @Test fun duplicateOnlyChangesDoNotCreateConflicts() {
        val f = Fixture()
        val child = f.method(0, descriptor = "Lfixture/Api;->read()Ljava/lang/String;", prime = false)
        val first = f.method(1, code = listOf(0x6e, 0x11))
        f.lazy(first, "invokes", MethodDataList(listOf(child, child)))
        val second = f.method(2, code = listOf(0x6e, 0x11))
        f.lazy(second, "invokes", MethodDataList(listOf(child)))
        assertSame(f.convert(first), f.convert(second))
    }

    @Test fun declaredAbstractAndNativeSnapshotsAreNotUnknownReferences() {
        for (flag in listOf(0x400, 0x100)) {
            val f = Fixture()
            val declaration = f.convert(f.method(1, modifiers = flag or 8))
            assertTrue(declaration.isStatic)
            assertSame(declaration, f.convert(f.method(0)))
        }
    }

    @Test fun emptySnapshotsCanRefreshWithoutMakingUnknownFlagsAuthoritative() {
        val cache = InstallerMethodSnapshots()
        val first = cache.remember(method(), declaredWithoutCode = false)
        assertEquals(null, cache.complete(first.descriptor))
        val second = cache.remember(method().copy(isStatic = true), declaredWithoutCode = false)
        assertTrue(second.isStatic)
        assertEquals(null, cache.complete(second.descriptor))
        val complete = cache.remember(method().copy(isStatic = true, annotationStrings = setOf("/info/layout/v2")), false)
        assertSame(complete, cache.complete(complete.descriptor))
        cache.clear()
        assertEquals(null, cache.complete(complete.descriptor))
    }

    @Test fun dexKitResultFixtureMatchesInstalledDependencyShape() {
        val f = Fixture()
        val method = f.method(1, modifiers = 8, code = listOf(0x12, 0x11), descriptor = "Lfixture/Api;->read()Ljava/lang/String;")
        assertEquals("Lfixture/Api;->read()Ljava/lang/String;", method.descriptor)
        assertEquals(8, method.modifiers)
        assertEquals(listOf(0x12, 0x11), method.opCodes)
        val field = f.field("Lfixture/Owner;->title:Ljava/lang/String;")
        assertEquals("Lfixture/Owner;->title:Ljava/lang/String;", field.descriptor)
        val converted = f.convert(method)
        assertEquals("fixture.Api", converted.owner)
        assertEquals("read", converted.name)
        assertEquals("java.lang.String", converted.returnType)
        assertTrue(converted.isStatic)
        assertEquals(listOf(0x12, 0x11), converted.opcodes)
    }

    private fun method() = InstallerMethod("Lfixture/Owner;->body()Ljava/lang/Object;", "fixture.Owner", "body", "java.lang.Object", emptyList(), false)

    private class Fixture {
        private val bridge: DexKitBridge
        private val index: InstallerDexKitIndex
        init {
            bridge = DexKitResultFixture.allocateBridge()
            index = InstallerDexKitIndex::class.java.getDeclaredConstructor(DexKitBridge::class.java)
                .apply { isAccessible = true }.newInstance(bridge)
        }

        fun method(dex: Int, modifiers: Int = 0, code: List<Int> = emptyList(),
                   descriptor: String = "Lfixture/Owner;->body()Ljava/lang/Object;", prime: Boolean = true): MethodData {
            val result = DexKitResultFixture.method(bridge, dex, modifiers, descriptor)
            if (prime) {
                lazy(result, "usingStrings", emptyList<String>())
                lazy(result, "annotations", emptyList<Any>())
                lazy(result, "invokes", MethodDataList())
                lazy(result, "usingFields", emptyList<UsingFieldData>())
                lazy(result, "opCodes", code)
            }
            return result
        }

        fun field(descriptor: String): FieldData = DexKitResultFixture.field(bridge, descriptor)

        fun lazy(value: Any, name: String, content: Any) {
            DexKitResultFixture.replaceLazy(value, name, content)
        }

        fun convert(data: MethodData): InstallerMethod = try {
            InstallerDexKitIndex::class.java.getDeclaredMethod("materialize", MethodData::class.java).apply { isAccessible = true }
                .invoke(index, data) as InstallerMethod
        } catch (error: InvocationTargetException) {
            throw error.targetException
        }
    }
}

/**
 * Instantiates inert DexKit result objects without native calls.
 *
 * [MethodData] and [FieldData] only expose private constructors, and their parameter lists change
 * between DexKit releases (2.3.0 inserted `accessFlags` before `descriptor`). Resolve the live
 * constructor by parameter role instead of pinning a signature so dependency updates fail here
 * with the actual constructor shape instead of a generic `NoSuchMethodException`.
 */
private object DexKitResultFixture {
    private const val METHOD_ID = 9
    private const val FIELD_ID = 4
    private const val CLASS_ID = 2
    private const val RETURN_TYPE_ID = 3

    fun allocateBridge(): DexKitBridge {
        // Allocate an inert Java object: no native constructor, open(), handle or target code is run.
        val type = Class.forName("sun.misc.Unsafe")
        val field = type.getDeclaredField("theUnsafe").apply { isAccessible = true }
        return type.getMethod("allocateInstance", Class::class.java).invoke(field.get(null), DexKitBridge::class.java) as DexKitBridge
    }

    fun method(bridge: DexKitBridge, dexId: Int, modifiers: Int, descriptor: String): MethodData {
        val result = instantiate(
            MethodData::class.java,
            bridge = bridge,
            descriptor = descriptor,
            baseInts = listOf(METHOD_ID, dexId, CLASS_ID, modifiers),
            trailingInts = listOf(RETURN_TYPE_ID),
            listValue = emptyList<Int>(),
        )
        check(result.descriptor == descriptor && result.modifiers == modifiers) {
            "DexKit MethodData constructor mapping changed: expected descriptor=$descriptor modifiers=$modifiers, " +
                "got descriptor=${result.descriptor} modifiers=${result.modifiers}; update DexKitResultFixture"
        }
        return result
    }

    fun field(bridge: DexKitBridge, descriptor: String): FieldData {
        val result = instantiate(
            FieldData::class.java,
            bridge = bridge,
            descriptor = descriptor,
            baseInts = listOf(FIELD_ID, 0, CLASS_ID, 0),
            trailingInts = listOf(RETURN_TYPE_ID),
            listValue = null,
        )
        check(result.descriptor == descriptor && result.modifiers == 0) {
            "DexKit FieldData constructor mapping changed: expected descriptor=$descriptor modifiers=0, " +
                "got descriptor=${result.descriptor} modifiers=${result.modifiers}; update DexKitResultFixture"
        }
        return result
    }

    fun replaceLazy(target: Any, name: String, content: Any) {
        val field = findField(target.javaClass, "${name}\$delegate")
            ?: throw AssertionError(
                "DexKit ${target.javaClass.name} no longer exposes lazy property '$name' " +
                    "(expected field '${name}\$delegate'); update DexKitResultFixture for the installed DexKit version"
            )
        check(Lazy::class.java.isAssignableFrom(field.type)) {
            "DexKit ${target.javaClass.name}.${field.name} is ${field.type.name}, expected a Kotlin Lazy delegate"
        }
        field.isAccessible = true
        field.set(target, lazyOf(content))
    }

    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> instantiate(
        type: Class<T>,
        bridge: DexKitBridge,
        descriptor: String,
        baseInts: List<Int>,
        trailingInts: List<Int>,
        listValue: List<Int>?,
    ): T {
        val constructors = type.declaredConstructors.filter { constructor ->
            !constructor.isSynthetic && constructor.parameterTypes.none { it.name.endsWith("DefaultConstructorMarker") }
        }
        val constructor = constructors.singleOrNull { it.parameterTypes.firstOrNull() == DexKitBridge::class.java }
            ?: throw AssertionError(
                "Unsupported ${type.name} constructor shape in DexKit; update DexKitResultFixture. " +
                    "Declared constructors: ${type.declaredConstructors.joinToString { describe(it) }}"
            )
        val parameters = constructor.parameterTypes
        val descriptorIndex = parameters.indexOf(String::class.java)
        check(descriptorIndex > 0 && parameters.indexOf(DexKitBridge::class.java) == 0) {
            "Unsupported ${type.name} constructor parameter order: ${describe(constructor)}"
        }

        var baseCursor = 0
        var trailingCursor = 0
        val arguments = Array<Any?>(parameters.size) { index ->
            val parameter = parameters[index]
            when {
                parameter == DexKitBridge::class.java -> bridge
                parameter == String::class.java -> if (index == descriptorIndex) descriptor else
                    throw AssertionError("Unexpected extra String parameter in ${type.name} constructor: ${describe(constructor)}")
                parameter == Int::class.javaPrimitiveType -> if (index < descriptorIndex) {
                    // Leading ints are id, dexId, classId, modifiers; additional flag ints (e.g. 2.3.0 accessFlags) mirror modifiers.
                    if (baseCursor < baseInts.size) baseInts[baseCursor++] else baseInts.last()
                } else {
                    trailingInts.getOrNull(trailingCursor++) ?: throw AssertionError(
                        "Unexpected extra int parameter in ${type.name} constructor: ${describe(constructor)}"
                    )
                }
                parameter == List::class.java -> listValue ?: throw AssertionError(
                    "Unexpected List parameter in ${type.name} constructor: ${describe(constructor)}"
                )
                else -> throw AssertionError(
                    "Unsupported ${type.name} constructor parameter ${parameter.name}: ${describe(constructor)}"
                )
            }
        }
        check(baseCursor >= baseInts.size && trailingCursor == trailingInts.size) {
            "Unsupported ${type.name} constructor parameter count: ${describe(constructor)}"
        }
        constructor.isAccessible = true
        return constructor.newInstance(*arguments) as T
    }

    private fun findField(type: Class<*>, name: String): Field? {
        var current: Class<*>? = type
        while (current != null) {
            current.declaredFields.firstOrNull { it.name == name }?.let { return it }
            current = current.superclass
        }
        return null
    }

    private fun describe(constructor: Constructor<*>): String =
        constructor.parameterTypes.joinToString(", ", "(", ")") { it.simpleName }
}

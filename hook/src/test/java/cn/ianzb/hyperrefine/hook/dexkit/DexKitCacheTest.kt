package cn.ianzb.hyperrefine.hook.dexkit

import cn.ianzb.hyperrefine.hook.dexkit.DexKitCacheManager.MemberDescriptor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.luckypray.dexkit.wrap.DexClass
import org.luckypray.dexkit.wrap.DexField
import org.luckypray.dexkit.wrap.DexMethod
import java.io.File

class DexKitCacheTest {
    @get:Rule val temporary = TemporaryFolder()

    private class Bar {
        @JvmField var alpha = 0f
        fun paint() = Unit
        fun draw() = Unit
    }

    private val type = Bar::class.java
    private val loader = requireNotNull(type.classLoader)
    private val owner = DexClass(type).serialize()
    private val alpha = type.getDeclaredField("alpha")
    private val paint = type.getDeclaredMethod("paint")
    private val draw = type.getDeclaredMethod("draw")
    private val fieldDescriptor = DexField(alpha).serialize()
    private val paintDescriptor = DexMethod(paint).serialize()
    private val drawDescriptor = DexMethod(draw).serialize()
    private val messages = mutableListOf<String>()
    private val file get() = File(temporary.root, "cache.json")

    private fun cache(identity: String? = "v1", os: String? = null) =
        JsonFileCache(file, identity, os, "test") { messages.add(it) }

    @Test
    fun staleFieldIsEvictedBeforeQueryAndReplacedOnDisk() {
        val key = "TopBarGradientHook#mask_alpha"
        val cache = cache()
        cache.putString(key, "$owner->q0:Lmissing/Type;")
        cache.putString("other", owner)
        cache.flush()
        val reopened = cache()
        var calls = 0
        val result = DexKitCacheManager.resolveMember(reopened, key, loader) {
            calls++
            assertNull(reopened.getString(key, null))
            MemberDescriptor(DexField(alpha), isStatic = false)
        }
        assertEquals(1, calls)
        assertEquals(alpha, result)
        assertTrue(messages.any { it.contains("NoSuchFieldException") })
        assertTrue(messages.any { it.contains("refreshed cache entry $key") })
        reopened.flush()
        val refreshed = cache()
        assertEquals(owner, refreshed.getString("other", null))
        assertEquals(fieldDescriptor, refreshed.getString(key, null))
        assertEquals(alpha, DexKitCacheManager.resolveMember(refreshed, key, loader) { error("unexpected query") })
    }

    @Test
    fun staleMethodIsReplacedAndThenResolvesWithoutQuery() {
        val key = "TopBarGradientHook#mask_painter"
        val cache = cache()
        cache.putString(key, "$owner->lvui(Lmissing/Canvas;)V")
        val result = DexKitCacheManager.resolveMember(cache, key, loader) {
            MemberDescriptor(DexMethod(paint), isStatic = false)
        }
        assertEquals(paint, result)
        assertTrue(messages.any { it.contains("NoSuchMethodException") })
        assertEquals(paintDescriptor, cache.getString(key, null))
        assertEquals(paint, DexKitCacheManager.resolveMember(cache, key, loader) { error("unexpected query") })
    }

    @Test
    fun malformedDescriptorFallsBackToClassLookup() {
        val cache = cache()
        cache.putString("class", "$owner->broken")
        assertEquals(type, DexKitCacheManager.resolveMember(cache, "class", loader) { MemberDescriptor(DexClass(type)) })
        assertEquals(type, DexKitCacheManager.resolveMember(cache, "class", loader) { error("unexpected query") })
    }

    @Test
    fun invalidMiddleEntryReplacesTheEntireListOnce() {
        val cache = cache()
        cache.putStringList("list", listOf(paintDescriptor, "$owner->old(Lmissing/Type;)V", drawDescriptor))
        var calls = 0
        val result = DexKitCacheManager.resolveMemberList(cache, "list", loader) {
            calls++
            assertNull(cache.getStringList("list", null))
            listOf(MemberDescriptor(DexMethod(draw)), MemberDescriptor(DexMethod(paint)))
        }
        assertEquals(1, calls)
        assertEquals(listOf(draw, paint), result)
        cache.flush()
        val reopened = cache()
        assertEquals(listOf(drawDescriptor, paintDescriptor), reopened.getStringList("list", null))
        assertEquals(result, DexKitCacheManager.resolveMemberList(reopened, "list", loader) { error("unexpected query") })
    }

    @Test
    fun emptyListIsAValidCacheHit() {
        val cache = cache()
        assertTrue(DexKitCacheManager.resolveMemberList(cache, "list", loader) { emptyList() }.isEmpty())
        cache.flush()
        val reopened = cache()
        val result = DexKitCacheManager.resolveMemberList(reopened, "list", loader) { error("unexpected query") }
        assertTrue(result.isEmpty())
    }

    @Test
    fun failedQueryPropagatesOnceAndEvictionPersists() {
        val cache = cache()
        cache.putString("key", "Lmissing/Bar;")
        cache.flush()
        val failure = IllegalStateException("finder failed")
        var calls = 0
        val thrown = assertThrows(IllegalStateException::class.java) {
            DexKitCacheManager.resolveMember(cache, "key", loader) {
                calls++
                throw failure
            }
        }
        assertSame(failure, thrown)
        assertEquals(1, calls)
        assertTrue(messages.any { it.contains("cache refresh failed for key") })
        cache.flush()
        assertNull(cache().getString("key", null))
    }

    @Test
    fun freshFieldIsResolvedBeforeItCanBeCached() {
        val cache = cache()
        cache.putString("single", "Lmissing/Bar;")
        cache.flush()
        val invalid = MemberDescriptor(DexField("$owner->missing:Lmissing/Type;"), isStatic = false)
        var calls = 0
        assertThrows(NoSuchFieldException::class.java) {
            DexKitCacheManager.resolveMember(cache, "single", loader) {
                calls++
                invalid
            }
        }
        assertEquals(1, calls)
        assertNull(cache.getString("single", null))
        cache.flush()
        assertNull(cache().getString("single", null))
    }

    @Test
    fun failedFreshMethodLeavesNoPartialListOnDisk() {
        val cache = cache()
        cache.putStringList("list", listOf("Lmissing/Bar;"))
        cache.flush()
        val valid = MemberDescriptor(DexMethod(paint), isStatic = false)
        val invalid = MemberDescriptor(DexMethod("$owner->missing(Lmissing/Type;)V"), isStatic = false)
        var calls = 0
        assertThrows(NoSuchMethodException::class.java) {
            DexKitCacheManager.resolveMemberList(cache, "list", loader) {
                calls++
                listOf(valid, invalid)
            }
        }
        assertEquals(1, calls)
        assertNull(cache.getStringList("list", null))
        cache.flush()
        assertNull(cache().getStringList("list", null))
    }

    @Test
    fun truncatedJsonIsRebuiltAndReusedOnNextOpen() {
        val original = cache()
        original.putString("field", fieldDescriptor)
        original.putStringList("list", listOf(paintDescriptor))
        original.flush()
        file.writeText(file.readText().trimEnd().dropLast(1))

        val recovered = cache()
        assertTrue(messages.any { it.contains("malformed JSON") })
        assertTrue(recovered.getAllKeys().isEmpty())
        var calls = 0
        val result = DexKitCacheManager.resolveMember(recovered, "field", loader) {
            calls++
            MemberDescriptor(DexField(alpha), isStatic = false)
        }
        assertEquals(alpha, result)
        assertEquals(1, calls)
        recovered.flush()

        val reopened = cache()
        assertEquals(setOf("field"), reopened.getAllKeys().toSet())
        assertEquals(alpha, DexKitCacheManager.resolveMember(reopened, "field", loader) { error("unexpected query") })
    }

    @Test
    fun oldFormatIsRejectedEvenWhenIdentityMatches() {
        file.writeText("""{"version":1,"pkgVersion":"v1","strings":{"key":"stale"},"lists":{"list":["stale"]}}""")
        val current = cache()
        assertTrue(current.getAllKeys().isEmpty())
        current.putString("key", "fresh")
        current.flush()
        assertEquals("fresh", cache().getString("key", null))
    }

    @Test
    fun apkAndSystemUiVersionMustMatchOnReload() {
        val original = cache("app1", "os1")
        original.putString("key", "value")
        original.putStringList("list", listOf("item"))
        original.flush()
        assertTrue(cache("app2", "os1").getAllKeys().isEmpty())
        assertTrue(cache("app1", "os2").getAllKeys().isEmpty())
        assertEquals(setOf("key", "list"), cache("app1", "os1").getAllKeys().toSet())
    }

    @Test
    fun unknownIdentityUsesMemoryWithoutReadingOrOverwritingDisk() {
        val original = cache()
        original.putString("key", "disk")
        original.flush()
        for (identity in listOf(null, "")) {
            val unknown = cache(identity)
            assertNull(unknown.getString("key", null))
            unknown.putString("key", "memory")
            unknown.flush()
            assertEquals("memory", unknown.getString("key", null))
            assertEquals("disk", cache().getString("key", null))
        }
    }

    @Test
    fun baseAndSplitApkChangesInvalidateTheIdentity() {
        val base = temporary.newFile("base.apk").apply { writeText("base") }
        val split = temporary.newFile("split.apk").apply { writeText("split") }
        fun identity() = requireNotNull(DexKitCacheManager.apkIdentity(base.path, arrayOf(split.path)))
        val original = identity()
        assertEquals(original, identity())
        assertNotEquals(original, DexKitCacheManager.apkIdentity(base.path, null))
        split.appendText("changed")
        val changedSplit = identity()
        assertNotEquals(original, changedSplit)
        assertTrue(base.setLastModified(base.lastModified() - 10_000L))
        assertNotEquals(changedSplit, identity())
    }

    @Test
    fun highVersionBitsInvalidateAnOtherwiseIdenticalApk() {
        val base = temporary.newFile("base.apk").apply { writeText("base") }
        val old = requireNotNull(DexKitCacheManager.apkIdentity(base.path, null, 1L))
        val updated = requireNotNull(DexKitCacheManager.apkIdentity(base.path, null, (1L shl 32) + 1L))
        val original = cache(old)
        original.putString("key", "old")
        original.flush()
        assertNull(cache(updated).getString("key", null))
    }

    @Test
    fun incompleteApkMetadataDisablesPersistence() {
        val base = temporary.newFile("base.apk").apply { writeText("base") }
        val empty = temporary.newFile("empty.apk")
        assertNull(DexKitCacheManager.apkIdentity(null, null))
        assertNull(DexKitCacheManager.apkIdentity(empty.path, null))
        assertNull(DexKitCacheManager.apkIdentity(base.path, arrayOf(file.path)))
        assertNull(DexKitCacheManager.apkIdentity(base.path, arrayOf(file.path), 42L))
    }
}

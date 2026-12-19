package cn.ianzb.hyperrefine.hook.systemui.glass

import java.lang.ref.WeakReference
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ColumnNodeCacheTest {

    private class FakeNode(val container: Boolean = true) {
        val children = ArrayList<FakeNode>()

        fun add(child: FakeNode): FakeNode {
            children.add(child)
            return this
        }
    }

    private class Entry(val snapshot: ColumnStructureSnapshot<FakeNode>)

    private fun newCache() = WeakNodeCache<FakeNode, Entry>(
        isContainer = { it.container },
        childCountOf = { if (it.container) it.children.size else 0 },
        childAt = { node, index -> if (node.container) node.children.getOrNull(index) else null },
    )

    private fun putEntry(cache: WeakNodeCache<FakeNode, Entry>, root: FakeNode): Entry {
        val entry = Entry(cache.snapshot(root))
        cache.put(root, entry)
        return entry
    }

    @Test
    fun cacheHitsOnlyWhenWholeTreeStructureIsUnchanged() {
        val cache = newCache()
        val root = FakeNode().add(FakeNode()).add(FakeNode(false))
        val entry = putEntry(cache, root)

        assertSame(entry, cache.get(root) { it.snapshot })
        assertSame(entry, cache.get(root) { it.snapshot })
    }

    @Test
    fun sameCountChildReplacementInvalidatesCache() {
        val cache = newCache()
        val root = FakeNode().add(FakeNode()).add(FakeNode())
        val entry = putEntry(cache, root)
        assertSame(entry, cache.get(root) { it.snapshot })

        root.children[1] = FakeNode()
        assertNull(cache.get(root) { it.snapshot })

        val refreshed = putEntry(cache, root)
        assertSame(refreshed, cache.get(root) { it.snapshot })
        root.children.removeAt(0)
        assertNull(cache.get(root) { it.snapshot })
    }

    @Test
    fun nestedLayoutChangesInvalidateCache() {
        val cache = newCache()
        val nested = FakeNode()
        val leaf = FakeNode(false)
        nested.add(leaf)
        val root = FakeNode().add(nested).add(FakeNode(false))
        val entry = putEntry(cache, root)
        assertSame(entry, cache.get(root) { it.snapshot })

        // 深层容器新增子视图。
        nested.add(FakeNode(false))
        assertNull(cache.get(root) { it.snapshot })

        // 重新缓存后深层容器同数量替换子视图。
        val refreshed = putEntry(cache, root)
        assertSame(refreshed, cache.get(root) { it.snapshot })
        nested.children[0] = FakeNode(false)
        assertNull(cache.get(root) { it.snapshot })

        // 嵌套容器自身被替换（根层数量不变但实例变化）。
        val root2 = FakeNode().add(FakeNode()).add(FakeNode(false))
        val cache2 = newCache()
        val entry2 = putEntry(cache2, root2)
        assertSame(entry2, cache2.get(root2) { it.snapshot })
        root2.children[0] = FakeNode()
        assertNull(cache2.get(root2) { it.snapshot })
    }

    @Test
    fun snapshotDoesNotRetainRootOrChildStrongly() {
        val cache = newCache()
        val refs = cacheTreeAndReturnWeakRefs(cache)
        assertTrue("cache/snapshot must not retain tree through strong references", awaitGc(*refs.toTypedArray()))
    }

    private fun cacheTreeAndReturnWeakRefs(cache: WeakNodeCache<FakeNode, Entry>): List<WeakReference<*>> {
        val root = FakeNode()
            .add(FakeNode().add(FakeNode(false)))
            .add(FakeNode(false))
        val refs = listOf(
            WeakReference(root),
            WeakReference(root.children[0]),
            WeakReference(root.children[0].children[0]),
        )
        putEntry(cache, root)
        return refs
    }

    private fun awaitGc(vararg refs: WeakReference<*>): Boolean {
        repeat(60) {
            if (refs.all { it.get() == null }) return true
            System.gc()
            Thread.sleep(10)
        }
        return refs.all { it.get() == null }
    }
}

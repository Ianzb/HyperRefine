package cn.ianzb.hyperrefine.hook.systemui.glass

import java.lang.ref.WeakReference
import java.util.WeakHashMap

/**
 * 视图树结构快照：只持有所在视图的弱引用，用于校验缓存节点是否仍属于同一次布局结构。
 * 任何层级新增/移除/替换子视图都会使 [matches] 返回 false。
 */
internal class ColumnStructureSnapshot<Node : Any>(
    root: Node,
    private val isContainer: (Node) -> Boolean,
    private val childCountOf: (Node) -> Int,
    private val childAt: (Node, Int) -> Node?,
) {
    private class Container<Node : Any>(node: Node, children: List<Node>) {
        private val nodeRef = WeakReference(node)
        private val childRefs = children.map { WeakReference(it) }

        val expectedChildCount: Int get() = childRefs.size

        fun node(): Node? = nodeRef.get()

        fun child(index: Int): Node? = childRefs[index].get()
    }

    private val containers = ArrayList<Container<Node>>()

    init {
        fun capture(node: Node) {
            if (!isContainer(node)) return
            val count = childCountOf(node)
            val children = ArrayList<Node>(count)
            for (i in 0 until count) {
                val child = childAt(node, i) ?: continue
                children.add(child)
                capture(child)
            }
            containers.add(Container(node, children))
        }
        capture(root)
    }

    fun matches(): Boolean {
        for (container in containers) {
            val node = container.node() ?: return false
            if (childCountOf(node) != container.expectedChildCount) return false
            for (i in 0 until container.expectedChildCount) {
                if (childAt(node, i) !== container.child(i)) return false
            }
        }
        return true
    }
}

/**
 * 以弱引用键缓存的节点表：键与值互不形成强引用链，且命中时必须通过结构快照校验。
 */
internal class WeakNodeCache<Node : Any, Entry : Any>(
    private val isContainer: (Node) -> Boolean,
    private val childCountOf: (Node) -> Int,
    private val childAt: (Node, Int) -> Node?,
) {
    private val entries = WeakHashMap<Node, Entry>()

    fun snapshot(root: Node): ColumnStructureSnapshot<Node> =
        ColumnStructureSnapshot(root, isContainer, childCountOf, childAt)

    fun get(root: Node, snapshotOf: (Entry) -> ColumnStructureSnapshot<Node>?): Entry? {
        val entry = entries[root] ?: return null
        val snapshot = snapshotOf(entry) ?: return null
        if (snapshot.matches()) return entry
        entries.remove(root)
        return null
    }

    fun put(root: Node, entry: Entry) {
        entries[root] = entry
    }
}

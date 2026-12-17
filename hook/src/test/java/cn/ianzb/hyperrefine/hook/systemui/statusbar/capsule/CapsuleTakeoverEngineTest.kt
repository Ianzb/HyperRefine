package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleTakeoverEngineTest {

    private class FakeGroup(var clipChildren: Boolean, var clipToPadding: Boolean)

    private class FakeChild(val originalParams: String) {
        var params: String = originalParams
        var zeroed = false
    }

    private class FakeTarget : CapsuleTakeoverTarget<FakeGroup> {
        val children = mutableListOf(FakeChild("lp1"), FakeChild("lp2"), FakeChild("lp3"))
        val clips = mutableListOf<FakeGroup>()

        var structureValid = true
        var capsuleAttached = false
        var detachCalls = 0
        var capsuleMeasured = CapsuleSize(24, 14)
        var padding = CapsuleInsets(2, 2, 2, 2)
        var nativeSize = CapsuleSize(40, 20)
        var batteryMeasured = CapsuleSize(40, 20)
        var failSetMeasured = false
        var failLayout = false
        var failTint = false
        var setMeasuredCalls = 0
        var measureCalls = 0
        var layoutCalls = 0
        var lastLayout = IntArray(4)
        var tintSyncCalls = 0
        var requestLayoutCalls = 0
        var takeoverEvents = mutableListOf<Boolean>()
        var iconsHidden = false
        val measureFailures = mutableListOf<Throwable>()
        val layoutFailures = mutableListOf<Throwable>()
        val activationFailures = mutableListOf<Throwable>()
        val cleanupFailures = mutableListOf<String>()

        fun nativeMeasure() {
            val anyZeroed = children.any { it.zeroed }
            batteryMeasured = if (anyZeroed) CapsuleSize(0, 0) else nativeSize
        }

        override fun resolveNativeChildren(): List<Any>? =
            if (structureValid) children.toList() else null

        override fun saveChildLayoutParams(child: Any): Any? = (child as FakeChild).params

        override fun zeroChildLayoutParams(child: Any) {
            val target = child as FakeChild
            target.params = "0x0"
            target.zeroed = true
        }

        override fun restoreChildLayoutParams(child: Any, saved: Any?) {
            val target = child as FakeChild
            target.params = (saved as? String) ?: target.originalParams
            target.zeroed = false
        }

        override fun attachCapsule(): Boolean {
            if (capsuleAttached) return true
            capsuleAttached = true
            return true
        }

        override fun detachCapsule() {
            if (capsuleAttached) {
                capsuleAttached = false
                detachCalls++
            }
        }

        override fun clipContainers(): List<FakeGroup> = clips

        override fun measureCapsule(): CapsuleSize {
            measureCalls++
            return capsuleMeasured
        }

        override fun capsuleMeasuredSize(): CapsuleSize = capsuleMeasured

        override fun batteryMeasuredSize(): CapsuleSize = batteryMeasured

        override fun batteryLayoutSize(): CapsuleSize = batteryMeasured

        override fun batteryPadding(): CapsuleInsets = padding

        override fun setBatteryMeasuredSize(size: CapsuleSize) {
            setMeasuredCalls++
            if (failSetMeasured) throw IllegalStateException("setMeasuredDimension unavailable")
            batteryMeasured = size
        }

        override fun layoutCapsule(left: Int, top: Int, width: Int, height: Int) {
            layoutCalls++
            if (failLayout) throw IllegalStateException("layout unavailable")
            lastLayout = intArrayOf(left, top, width, height)
        }

        override fun syncTint() {
            tintSyncCalls++
            if (failTint) throw IllegalStateException("tint unavailable")
        }

        override fun requestBatteryLayout() {
            requestLayoutCalls++
            nativeMeasure()
        }

        override fun onTakeoverChanged(active: Boolean) {
            takeoverEvents.add(active)
            iconsHidden = active
        }

        override fun logMeasureFailure(error: Throwable) { measureFailures.add(error) }
        override fun logLayoutFailure(error: Throwable) { layoutFailures.add(error) }
        override fun logActivationFailure(error: Throwable) { activationFailures.add(error) }
        override fun logCleanupFailure(stage: String, error: Throwable) { cleanupFailures.add(stage) }
    }

    private fun newChain(): CapsuleClipChain<FakeGroup> = CapsuleClipChain(
        { it.clipChildren },
        { group, value -> group.clipChildren = value },
        { it.clipToPadding },
        { group, value -> group.clipToPadding = value },
    )

    private fun assertChildrenRestored(target: FakeTarget) {
        assertEquals(listOf("lp1", "lp2", "lp3"), target.children.map { it.params })
        assertTrue(target.children.none { it.zeroed })
    }

    @Test fun successfulTakeoverMeasuresLayoutsAndRestoresNativeState() {
        val clip = FakeGroup(clipChildren = true, clipToPadding = true)
        val target = FakeTarget().apply { clips += clip }
        val chain = newChain()
        val engine = CapsuleTakeoverEngine(chain)

        assertTrue(engine.activate(target) { target.syncTint() })
        assertEquals(CapsuleTakeoverEngine.Phase.ACTIVE, engine.currentPhase)
        assertTrue(engine.isActive())
        assertTrue(target.children.all { it.zeroed })
        assertEquals(listOf("0x0", "0x0", "0x0"), target.children.map { it.params })
        assertFalse(clip.clipChildren)
        assertFalse(clip.clipToPadding)
        assertEquals(1, chain.holders(clip))
        assertTrue(target.capsuleAttached)
        assertTrue(target.iconsHidden)
        assertEquals(listOf(true), target.takeoverEvents)
        assertEquals(1, target.requestLayoutCalls)
        // 模拟原生电池在子 View 归零后的 onMeasure：尺寸为 0，等待胶囊尺寸覆盖。
        assertEquals(CapsuleSize(0, 0), target.batteryMeasured)

        engine.afterMeasure(target)
        assertTrue(engine.isActive())
        assertEquals(1, target.measureCalls)
        assertEquals(1, target.setMeasuredCalls)
        assertEquals(CapsuleSize(28, 18), target.batteryMeasured)

        engine.afterLayout(target)
        assertTrue(engine.isActive())
        assertEquals(1, target.layoutCalls)
        assertArrayEquals(intArrayOf(2, 2, 24, 14), target.lastLayout)
        // 激活初始化时同步一次，afterLayout 布局完成后再同步一次。
        assertEquals(2, target.tintSyncCalls)

        assertTrue(engine.deactivate(target))
        assertFalse(engine.isActive())
        assertFalse(engine.isFailed())
        assertChildrenRestored(target)
        assertTrue(clip.clipChildren)
        assertTrue(clip.clipToPadding)
        assertEquals(0, chain.holders(clip))
        assertFalse(target.capsuleAttached)
        assertEquals(1, target.detachCalls)
        assertFalse(target.iconsHidden)
        assertEquals(listOf(true, false), target.takeoverEvents)
        // 撤销后原生电池按恢复的子 View 重新测量，回到原生尺寸。
        assertEquals(CapsuleSize(40, 20), target.batteryMeasured)
        assertEquals(2, target.requestLayoutCalls)
        assertTrue(target.measureFailures.isEmpty())
        assertTrue(target.layoutFailures.isEmpty())
        assertTrue(target.activationFailures.isEmpty())
        assertTrue(target.cleanupFailures.isEmpty())
    }

    @Test fun measureReflectionFailureRollsBackEverythingAndStopsRetrying() {
        val clip = FakeGroup(clipChildren = true, clipToPadding = true)
        val target = FakeTarget().apply {
            clips += clip
            failSetMeasured = true
        }
        val chain = newChain()
        val engine = CapsuleTakeoverEngine(chain)

        assertTrue(engine.activate(target) { target.syncTint() })
        assertEquals(CapsuleSize(0, 0), target.batteryMeasured)

        engine.afterMeasure(target)

        assertFalse(engine.isActive())
        assertTrue(engine.isFailed())
        assertEquals(CapsuleTakeoverEngine.Phase.FAILED, engine.currentPhase)
        assertChildrenRestored(target)
        assertTrue(clip.clipChildren)
        assertTrue(clip.clipToPadding)
        assertEquals(0, chain.holders(clip))
        assertFalse(target.capsuleAttached)
        assertEquals(1, target.detachCalls)
        assertFalse(target.iconsHidden)
        assertEquals(listOf(true, false), target.takeoverEvents)
        // 失败时已恢复原生子 View 并只请求一次重排，电池回到原生尺寸。
        assertEquals(CapsuleSize(40, 20), target.batteryMeasured)
        assertEquals(1, target.setMeasuredCalls)
        assertEquals(1, target.measureFailures.size)
        assertTrue(target.layoutFailures.isEmpty())
        assertTrue(target.cleanupFailures.isEmpty())

        // 失败后保持 FAILED：后续 measure/layout 回调不再尝试、不再请求布局，避免布局循环。
        val relayouts = target.requestLayoutCalls
        val measuredCalls = target.measureCalls
        val setMeasuredCalls = target.setMeasuredCalls
        val layoutCalls = target.layoutCalls
        val detachCalls = target.detachCalls
        repeat(3) {
            engine.afterMeasure(target)
            engine.afterLayout(target)
        }
        assertEquals(relayouts, target.requestLayoutCalls)
        assertEquals(measuredCalls, target.measureCalls)
        assertEquals(setMeasuredCalls, target.setMeasuredCalls)
        assertEquals(layoutCalls, target.layoutCalls)
        assertEquals(detachCalls, target.detachCalls)
        assertEquals(1, target.measureFailures.size)
        assertEquals(CapsuleSize(40, 20), target.batteryMeasured)
        assertTrue(clip.clipChildren)
        assertTrue(clip.clipToPadding)
        assertTrue(target.children.none { it.zeroed })
        assertFalse(target.iconsHidden)
        assertFalse(target.capsuleAttached)
    }

    @Test fun layoutFailureRollsBackAndLogsOnSeparateChannel() {
        val clip = FakeGroup(clipChildren = true, clipToPadding = true)
        val target = FakeTarget().apply {
            clips += clip
            failSetMeasured = true
        }
        val chain = newChain()
        val engine = CapsuleTakeoverEngine(chain)

        // 第一次接管：测量反射失败，记录 measure 通道并回滚。
        assertTrue(engine.activate(target) { target.syncTint() })
        engine.afterMeasure(target)
        assertTrue(engine.isFailed())
        assertEquals(1, target.measureFailures.size)
        assertTrue(target.layoutFailures.isEmpty())

        // 显式重试：测量成功但布局失败，必须走独立的 layout 日志通道并再次完整回滚。
        target.failSetMeasured = false
        target.failLayout = true
        assertTrue(engine.activate(target) { target.syncTint() })
        assertEquals(CapsuleTakeoverEngine.Phase.ACTIVE, engine.currentPhase)
        engine.afterMeasure(target)
        assertEquals(CapsuleSize(28, 18), target.batteryMeasured)
        engine.afterLayout(target)

        assertFalse(engine.isActive())
        assertTrue(engine.isFailed())
        assertChildrenRestored(target)
        assertTrue(clip.clipChildren)
        assertTrue(clip.clipToPadding)
        assertEquals(0, chain.holders(clip))
        assertFalse(target.capsuleAttached)
        assertEquals(2, target.detachCalls)
        assertFalse(target.iconsHidden)
        assertEquals(CapsuleSize(40, 20), target.batteryMeasured)
        assertEquals(1, target.measureFailures.size)
        assertEquals(1, target.layoutFailures.size)
        assertTrue(target.cleanupFailures.isEmpty())

        val relayouts = target.requestLayoutCalls
        val layouts = target.layoutCalls
        repeat(3) {
            engine.afterMeasure(target)
            engine.afterLayout(target)
        }
        assertEquals(relayouts, target.requestLayoutCalls)
        assertEquals(layouts, target.layoutCalls)
        assertEquals(1, target.layoutFailures.size)
        assertEquals(1, target.measureFailures.size)
        assertEquals(CapsuleSize(40, 20), target.batteryMeasured)
    }

    @Test fun activationInitFailureRollsBackNativeState() {
        val clip = FakeGroup(clipChildren = true, clipToPadding = true)
        val target = FakeTarget().apply {
            clips += clip
            failTint = true
        }
        val chain = newChain()
        val engine = CapsuleTakeoverEngine(chain)

        assertFalse(engine.activate(target) { target.syncTint() })

        assertFalse(engine.isActive())
        assertTrue(engine.isFailed())
        assertChildrenRestored(target)
        assertTrue(clip.clipChildren)
        assertTrue(clip.clipToPadding)
        assertEquals(0, chain.holders(clip))
        assertFalse(target.capsuleAttached)
        assertEquals(1, target.detachCalls)
        assertFalse(target.iconsHidden)
        assertEquals(listOf(false), target.takeoverEvents)
        assertEquals(CapsuleSize(40, 20), target.batteryMeasured)
        assertEquals(1, target.requestLayoutCalls)
        assertEquals(1, target.activationFailures.size)
        assertTrue(target.measureFailures.isEmpty())
        assertTrue(target.layoutFailures.isEmpty())
    }

    @Test fun sharedAncestorClipIsRefCountedAcrossSessions() {
        val shared = FakeGroup(clipChildren = true, clipToPadding = true)
        val mixed = FakeGroup(clipChildren = false, clipToPadding = true)
        val chain = newChain()
        val engineA = CapsuleTakeoverEngine(chain)
        val engineB = CapsuleTakeoverEngine(chain)
        val targetA = FakeTarget().apply {
            clips += listOf(shared, mixed)
        }
        val targetB = FakeTarget().apply {
            clips += listOf(shared, mixed)
        }

        assertTrue(engineA.activate(targetA) { targetA.syncTint() })
        assertEquals(1, chain.holders(shared))
        assertEquals(1, chain.holders(mixed))
        assertFalse(shared.clipChildren)
        assertFalse(shared.clipToPadding)
        assertFalse(mixed.clipChildren)
        assertFalse(mixed.clipToPadding)

        // 第二个宿主共享同一祖先：只增加计数，不能把已关闭的状态当成新基线。
        assertTrue(engineB.activate(targetB) { targetB.syncTint() })
        assertEquals(2, chain.holders(shared))
        assertEquals(2, chain.holders(mixed))

        // A 接管失败回滚，B 仍在接管：共享祖先必须保持关闭裁剪，不受 A 卸载影响。
        targetA.failSetMeasured = true
        engineA.afterMeasure(targetA)
        assertTrue(engineA.isFailed())
        assertTrue(engineB.isActive())
        assertEquals(1, chain.holders(shared))
        assertEquals(1, chain.holders(mixed))
        assertFalse(shared.clipChildren)
        assertFalse(shared.clipToPadding)
        assertFalse(mixed.clipChildren)
        assertFalse(mixed.clipToPadding)
        assertChildrenRestored(targetA)
        assertFalse(targetA.iconsHidden)
        assertTrue(targetB.iconsHidden)

        // 最后一个宿主释放后才恢复各自原本的裁剪属性。
        assertTrue(engineB.deactivate(targetB))
        assertEquals(0, chain.holders(shared))
        assertEquals(0, chain.holders(mixed))
        assertTrue(shared.clipChildren)
        assertTrue(shared.clipToPadding)
        assertFalse(mixed.clipChildren)
        assertTrue(mixed.clipToPadding)
    }
}

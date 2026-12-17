package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CapsuleTileCaptureTest {

    private class FakeTile(val initialSpec: String) {
        var spec: String = initialSpec
    }

    private class CountingReader {
        var calls = 0
        val read: (Any) -> String = { tile ->
            calls++
            (tile as FakeTile).spec
        }
    }

    @Test fun gatedOffSkipsReflectionAndAllocation() {
        val reader = CountingReader()
        val capture = CapsuleTileCapture(reader.read)
        val tile = FakeTile("wifi")

        assertFalse(capture.recordTile(tile, needed = false))
        assertFalse(capture.recordTile(tile, needed = false, refreshSpec = true))
        assertFalse(capture.recordTile(null, needed = true))
        assertEquals(0, reader.calls)
        assertTrue(capture.tilesSnapshot().isEmpty())
        assertFalse(capture.hasTile(tile))
    }

    @Test fun repeatedRecordsOfSameTileSkipReflection() {
        val reader = CountingReader()
        val capture = CapsuleTileCapture(reader.read)
        val tile = FakeTile("wifi")

        assertTrue(capture.recordTile(tile, needed = true))
        assertEquals(1, reader.calls)
        // getState / refreshState / handleStateUpdate 等高频路径重复记录同一对象：
        // 不再反射读取 Spec，也不创建新的弱引用。
        repeat(50) {
            assertFalse(capture.recordTile(tile, needed = true))
        }
        assertEquals(1, reader.calls)
        val snapshot = capture.tilesSnapshot()
        assertEquals(1, snapshot.size)
        assertEquals("wifi", snapshot[0].first)
        assertTrue(snapshot[0].second === tile)
        assertTrue(capture.hasTile(tile))
    }

    @Test fun newTileReadsSpecOnceAndEmptySpecIsIgnored() {
        val reader = CountingReader()
        val capture = CapsuleTileCapture(reader.read)
        val wifi = FakeTile("wifi")
        val empty = FakeTile("")
        val flashlight = FakeTile("flashlight")

        assertTrue(capture.recordTile(wifi, needed = true))
        assertFalse(capture.recordTile(empty, needed = true))
        assertTrue(capture.recordTile(flashlight, needed = true))
        assertEquals(3, reader.calls)
        assertEquals(
            listOf("wifi" to wifi, "flashlight" to flashlight),
            capture.tilesSnapshot().map { it.first to it.second },
        )
    }

    @Test fun refreshSpecOnlyUpdatesWhenSpecChangesOrClears() {
        val reader = CountingReader()
        val capture = CapsuleTileCapture(reader.read)
        val tile = FakeTile("wifi")
        assertTrue(capture.recordTile(tile, needed = true))
        assertEquals(1, reader.calls)

        // 显式刷新但规格未变化：读取一次但不重建条目。
        assertFalse(capture.recordTile(tile, needed = true, refreshSpec = true))
        assertEquals(2, reader.calls)
        assertEquals(listOf("wifi"), capture.tilesSnapshot().map { it.first })

        // 规格变化：替换旧键。
        tile.spec = "mobile"
        assertTrue(capture.recordTile(tile, needed = true, refreshSpec = true))
        assertEquals(3, reader.calls)
        assertEquals(listOf("mobile"), capture.tilesSnapshot().map { it.first })

        // 刷新为空规格：移除失效条目并返回 false。
        tile.spec = ""
        assertFalse(capture.recordTile(tile, needed = true, refreshSpec = true))
        assertTrue(capture.tilesSnapshot().isEmpty())
        assertFalse(capture.hasTile(tile))
    }

    @Test fun hostsAreDeduplicatedAndGateable() {
        val capture = CapsuleTileCapture { "" }
        val host = Any()

        assertFalse(capture.recordHost(host, enabled = false))
        assertFalse(capture.recordHost(null, enabled = true))
        assertTrue(capture.hostsSnapshot().isEmpty())

        assertTrue(capture.recordHost(host, enabled = true))
        assertFalse(capture.recordHost(host, enabled = true))
        assertEquals(1, capture.hostsSnapshot().size)
        assertTrue(capture.hostsSnapshot()[0] === host)
    }

    @Test fun clearTilesKeepsHostsWhileClearAllDropsBoth() {
        val capture = CapsuleTileCapture { (it as FakeTile).spec }
        val host = Any()
        val tile = FakeTile("wifi")
        capture.recordHost(host)
        capture.recordTile(tile, needed = true)

        capture.clearTiles()
        assertFalse(capture.hasTile(tile))
        assertTrue(capture.tilesSnapshot().isEmpty())
        assertEquals(1, capture.hostsSnapshot().size)

        capture.recordTile(tile, needed = true)
        capture.clearAll()
        assertTrue(capture.tilesSnapshot().isEmpty())
        assertTrue(capture.hostsSnapshot().isEmpty())
    }
}

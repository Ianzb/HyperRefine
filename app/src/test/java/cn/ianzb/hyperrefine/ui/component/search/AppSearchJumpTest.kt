package cn.ianzb.hyperrefine.ui.component.search

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class AppSearchJumpTest {

    @Test
    fun requestReplacesPendingAndConsumeOnlyClearsSameRequest() {
        AppSearchJump.clear()
        AppSearchJump.request("first")
        val first = AppSearchJump.pending
        assertEquals("first", first?.specKey)

        AppSearchJump.request("second")
        val second = AppSearchJump.pending
        assertEquals("second", second?.specKey)

        // 旧请求的消费不能清掉之后新登记的请求。
        AppSearchJump.consume(first!!)
        assertSame(second, AppSearchJump.pending)

        AppSearchJump.consume(second!!)
        assertNull(AppSearchJump.pending)
    }

    @Test
    fun requestingSameKeyCreatesDistinctRequestInstance() {
        AppSearchJump.clear()
        AppSearchJump.request("same")
        val first = AppSearchJump.pending
        AppSearchJump.request("same")
        val second = AppSearchJump.pending
        assertNotNull(first)
        assertNotNull(second)
        // 连续命中同一配置项也必须生成新实例，才能重新触发定位与闪烁。
        assertNotSame(first, second)
        assertEquals("same", second?.specKey)

        // 先消费旧实例不能吞掉之后登记的同键新请求。
        AppSearchJump.consume(first!!)
        assertSame(second, AppSearchJump.pending)
        AppSearchJump.clear()
        assertNull(AppSearchJump.pending)
    }

    @Test
    fun clearDropsPendingRequest() {
        AppSearchJump.request("key")
        AppSearchJump.clear()
        assertNull(AppSearchJump.pending)
    }
}

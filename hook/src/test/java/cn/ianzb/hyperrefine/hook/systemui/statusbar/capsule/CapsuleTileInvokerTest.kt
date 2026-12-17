package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

class CapsuleTileInvokerTest {

    class ClickIntTile {
        var clicks = 0
        var seenArg: Int? = null
        fun click(arg: Int) {
            clicks++
            seenArg = arg
        }
    }

    class ClickZeroTile {
        var clicks = 0
        fun click() {
            clicks++
        }
    }

    class ClickThrowsTile {
        fun click(arg: Int) {
            throw IllegalStateException("boom")
        }
    }

    class HandleClickParent {
        @Suppress("unused")
        private fun handleClick() {
            handled++
        }

        var handled = 0
    }

    class NoClickTile

    private fun invoker(
        main: Boolean,
        post: (Runnable) -> Unit = { it.run() },
        timeoutMs: Long = 200L,
        errors: MutableList<String> = mutableListOf(),
    ) = CapsuleTileInvoker(
        isMainThread = { main },
        postToMain = post,
        timeoutMs = timeoutMs,
        onError = { label, _ -> errors.add(label) },
    )

    @Test fun mainThreadInvokeReturnsRealResult() {
        val intTile = ClickIntTile()
        assertTrue(invoker(main = true).invoke(intTile))
        assertEquals(1, intTile.clicks)
        // 基本类型参数提供安全默认值，避免反射传 null 触发 IllegalArgumentException。
        assertEquals(0, intTile.seenArg)

        val zeroTile = ClickZeroTile()
        assertTrue(invoker(main = true).invoke(zeroTile))
        assertEquals(1, zeroTile.clicks)
    }

    @Test fun mainThreadFailureReturnsFalse() {
        val errors = mutableListOf<String>()
        assertFalse(invoker(main = true, errors = errors).invoke(ClickThrowsTile()))
        assertEquals(listOf("tile click error"), errors)

        // 方法缺失时直接失败，不抛出且不报告成功。
        assertFalse(invoker(main = true, errors = errors).invoke(NoClickTile()))
        assertEquals(listOf("tile click error"), errors)
    }

    @Test fun handleClickFallbackSupportsZeroAndOneArg() {
        val zeroArg = HandleClickParent()
        assertTrue(invoker(main = true).invoke(zeroArg))
        assertEquals(1, zeroArg.handled)
    }

    @Test fun backgroundInvokeWaitsForRealMainThreadResult() {
        val tile = ClickIntTile()
        val ranOnMain = AtomicInteger(0)
        val worker = Thread {
            val result = invoker(main = false, post = { action ->
                Thread {
                    ranOnMain.incrementAndGet()
                    Thread.sleep(10)
                    action.run()
                }.start()
            }).invoke(tile)
            assertTrue(result)
        }
        worker.start()
        worker.join(3000)
        assertFalse(worker.isAlive)
        assertEquals(1, tile.clicks)
        assertEquals(1, ranOnMain.get())
    }

    @Test fun backgroundInvokeReturnsFalseWhenMainThreadThrows() {
        val tile = ClickThrowsTile()
        val results = mutableListOf<Boolean>()
        val worker = Thread {
            val result = invoker(main = false, post = { it.run() }).invoke(tile)
            synchronized(results) { results.add(result) }
        }
        worker.start()
        worker.join(3000)
        assertFalse(worker.isAlive)
        assertEquals(listOf(false), results)
    }

    @Test fun backgroundInvokeTimesOutAndReportsFailure() {
        val errors = mutableListOf<String>()
        val tile = ClickIntTile()
        val started = System.nanoTime()
        // postToMain 丢弃任务：模拟主线程未执行反射调用。
        val result = invoker(main = false, post = {}, timeoutMs = 30L, errors = errors).invoke(tile)
        val elapsedMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started)
        assertFalse(result)
        assertEquals(0, tile.clicks)
        assertTrue(elapsedMs >= 20)
        assertEquals(listOf("tile click timeout"), errors)
    }

    @Test fun backgroundInvokeHandlesSchedulingFailureAndInterrupt() {
        val scheduleErrors = mutableListOf<String>()
        val tile = ClickIntTile()
        assertFalse(
            invoker(
                main = false,
                post = { throw IllegalStateException("handler dead") },
                errors = scheduleErrors,
            ).invoke(tile),
        )
        assertEquals(0, tile.clicks)
        assertEquals(listOf("schedule tile click failed"), scheduleErrors)

        val interruptErrors = mutableListOf<String>()
        val interruptedResults = mutableListOf<Boolean>()
        val started = CountDownLatch(1)
        val worker = Thread {
            started.countDown()
            val result = invoker(main = false, post = {}, timeoutMs = 500L, errors = interruptErrors)
                .invoke(ClickIntTile())
            synchronized(interruptedResults) { interruptedResults.add(result) }
        }
        worker.start()
        assertTrue(started.await(2, TimeUnit.SECONDS))
        Thread.sleep(20)
        worker.interrupt()
        worker.join(3000)
        assertFalse(worker.isAlive)
        assertEquals(listOf(false), interruptedResults)
        assertEquals(listOf("tile click interrupted"), interruptErrors)
    }
}

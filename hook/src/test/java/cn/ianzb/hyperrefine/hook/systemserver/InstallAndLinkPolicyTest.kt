package cn.ianzb.hyperrefine.hook.systemserver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicReference

class InstallAndLinkPolicyTest {

    @Test
    fun lowApiBypassSetsOnlyBypassBitInsideWindow() {
        val flag = InstallPolicy.INSTALL_BYPASS_LOW_TARGET_SDK_BLOCK
        assertEquals(0x01000000, flag)
        assertEquals(16777216, flag)

        val original = 0x00002020
        assertEquals(original, InstallPolicy.applyInstallFlags(original, false))
        assertEquals(original or flag, InstallPolicy.applyInstallFlags(original, true))
        assertEquals(flag, InstallPolicy.applyInstallFlags(flag, true))
        assertEquals(0x7fffffff, InstallPolicy.applyInstallFlags(0x7fffffff, true))
    }

    @Test
    fun installWindowTrackerNestingAndExceptionSafety() {
        val tracker = InstallWindowTracker()
        assertFalse(tracker.isActive())
        assertEquals(0, tracker.currentDepth())

        val nestedResult = tracker.runInWindow {
            assertTrue(tracker.isActive())
            assertEquals(1, tracker.currentDepth())
            val inner = tracker.runInWindow {
                assertEquals(2, tracker.currentDepth())
                "inner-ok"
            }
            assertEquals(1, tracker.currentDepth())
            inner
        }
        assertEquals("inner-ok", nestedResult)
        assertFalse(tracker.isActive())
        assertEquals(0, tracker.currentDepth())

        val failed = runCatching {
            tracker.runInWindow {
                assertTrue(tracker.isActive())
                throw IllegalStateException("prepare-failed")
            }
        }
        assertTrue(failed.isFailure)
        assertEquals("prepare-failed", failed.exceptionOrNull()?.message)
        assertFalse(tracker.isActive())
        assertEquals(0, tracker.currentDepth())
    }

    @Test
    fun installWindowTrackerIsIsolatedBetweenThreads() {
        val tracker = InstallWindowTracker()
        val childInsideWindow = AtomicReference<Boolean>(false)
        val childAfterWindow = AtomicReference<Boolean>(true)
        val mainActiveDuringChild = AtomicReference<Boolean>(true)

        val thread = Thread {
            tracker.runInWindow {
                childInsideWindow.set(tracker.isActive())
            }
            childAfterWindow.set(tracker.isActive())
        }
        thread.start()
        thread.join()

        mainActiveDuringChild.set(tracker.isActive())
        assertTrue(childInsideWindow.get() == true)
        assertFalse(childAfterWindow.get())
        assertFalse(mainActiveDuringChild.get())
        assertFalse(tracker.isActive())
    }

    @Test
    fun persistentOverrideOnlyAppliesInsideInstallWindow() {
        assertFalse(InstallPolicy.effectivePersistent(true, true))
        assertTrue(InstallPolicy.effectivePersistent(true, false))
        assertFalse(InstallPolicy.effectivePersistent(false, true))
        assertFalse(InstallPolicy.effectivePersistent(false, false))
    }

    @Test
    fun storeBypassRewritesMimarketDetailsAndWrapsChooser() {
        val d = StoreLinkPolicy.decideStoreLink(
            action = "android.intent.action.VIEW",
            scheme = "mimarket",
            host = "details",
            path = null,
            hasIdParam = true,
            hasPackage = true,
            hasResetFlag = true,
            enabledBypass = true,
            enabledMini = false,
        )
        assertNotNull(d)
        assertEquals("market", d!!.scheme)
        assertNull(d.path)
        assertTrue(d.clearPackage)
        assertTrue(d.clearResetFlag)
        assertTrue(d.wrapChooser)
    }

    @Test
    fun storeBypassIgnoresNonViewNonMarketAndMissingId() {
        assertNull(
            StoreLinkPolicy.decideStoreLink(
                "android.intent.action.CHOOSER", "market", "details", null, true, true, true, true, true,
            ),
        )
        assertNull(
            StoreLinkPolicy.decideStoreLink(
                "android.intent.action.VIEW", "https", "example.com", "/", true, true, true, true, false,
            ),
        )
        // market://details 但缺少 id 参数时不包选择器也不去包名
        assertNull(
            StoreLinkPolicy.decideStoreLink(
                "android.intent.action.VIEW", "market", "details", "", false, true, true, true, false,
            ),
        )
        // 非 details host 不受 bypass 影响
        assertNull(
            StoreLinkPolicy.decideStoreLink(
                "android.intent.action.VIEW", "market", "apps", "/home", true, true, true, true, false,
            ),
        )
        // 两开关均关闭时直接放行
        assertNull(
            StoreLinkPolicy.decideStoreLink(
                "android.intent.action.VIEW", "mimarket", "details", null, true, true, true, false, false,
            ),
        )
    }

    @Test
    fun marketDetailMiniRewritesPathWithoutChooserAndIsIdempotent() {
        val first = StoreLinkPolicy.decideStoreLink(
            action = "android.intent.action.VIEW",
            scheme = "mimarket",
            host = "details",
            path = "/",
            hasIdParam = true,
            hasPackage = true,
            hasResetFlag = true,
            enabledBypass = false,
            enabledMini = true,
        )
        assertNotNull(first)
        assertEquals("market", first!!.scheme)
        assertEquals("/detailmini", first.path)
        assertTrue(first.clearPackage)
        assertTrue(first.clearResetFlag)
        assertFalse(first.wrapChooser)

        // 模拟改写后的 Intent 再次经过同一策略：完全无变更（幂等）
        val second = StoreLinkPolicy.decideStoreLink(
            action = "android.intent.action.VIEW",
            scheme = first.scheme,
            host = "details",
            path = first.path,
            hasIdParam = true,
            hasPackage = false,
            hasResetFlag = false,
            enabledBypass = false,
            enabledMini = true,
        )
        assertNull(second)

        // 非标准详情路径（如 /search）不强行改写为 detailmini
        assertNull(
            StoreLinkPolicy.decideStoreLink(
                "android.intent.action.VIEW", "market", "details", "/search", true, true, true, false, true,
            ),
        )
    }

    @Test
    fun storeLinkHookSupportsBothOptionsInFixedOrder() {
        assertEquals(
            listOf(
                SystemServerExtraKeys.FORCE_MI_STORE_BYPASS,
                SystemServerExtraKeys.MARKET_OPEN_FREEFORM,
            ),
            StoreLinkHook.SUPPORTED_KEYS,
        )
        assertEquals(
            SystemServerExtraKeys.MARKET_OPEN_FREEFORM,
            StoreLinkHook(listOf(SystemServerExtraKeys.MARKET_OPEN_FREEFORM)).key,
        )
        assertEquals(
            listOf(
                SystemServerExtraKeys.FORCE_MI_STORE_BYPASS,
                SystemServerExtraKeys.MARKET_OPEN_FREEFORM,
            ),
            StoreLinkHook(
                listOf(
                    SystemServerExtraKeys.FORCE_MI_STORE_BYPASS,
                    SystemServerExtraKeys.MARKET_OPEN_FREEFORM,
                ),
            ).keys,
        )
    }

    @Test
    fun storeBypassAndMiniCombinedNeverDoubleWrapChooser() {
        val combined = StoreLinkPolicy.decideStoreLink(
            action = "android.intent.action.VIEW",
            scheme = "mimarket",
            host = "details",
            path = null,
            hasIdParam = true,
            hasPackage = true,
            hasResetFlag = false,
            enabledBypass = true,
            enabledMini = true,
        )
        assertNotNull(combined)
        assertEquals("market", combined!!.scheme)
        assertEquals("/detailmini", combined.path)
        assertTrue(combined.wrapChooser)

        // 已被包装为 CHOOSER 的 Intent 不再触发任何改写
        assertNull(
            StoreLinkPolicy.decideStoreLink(
                "android.intent.action.CHOOSER", "market", "details", "/detailmini", true, false, false, true, true,
            ),
        )
    }

    @Test
    fun downloadUiBypassMatchesOnlyViewDownloads() {
        assertTrue(StoreLinkPolicy.shouldBypassDownloadUi("android.intent.action.VIEW_DOWNLOADS"))
        assertFalse(StoreLinkPolicy.shouldBypassDownloadUi("android.intent.action.CHOOSER"))
        assertFalse(StoreLinkPolicy.shouldBypassDownloadUi("android.intent.action.VIEW"))
        assertFalse(StoreLinkPolicy.shouldBypassDownloadUi(null))
    }
}

package cn.ianzb.hyperrefine.hook.securitycenter.sidebar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SidebarReloadScopeTest {
    private val scope = SidebarReloadScope()
    private val owner = Any()
    private val list = mutableListOf(1, 2)

    @Test fun onlyOneListWithinReloadSharesLimit() {
        assertNull(scope.limit(owner, list))
        scope.during(owner, 1) {
            assertEquals(3, scope.limit(owner, list))
            list.add(3)
            assertEquals(3, scope.limit(owner, list))
            assertNull(scope.limit(Any(), list))
            assertNull(scope.limit(owner, list.toList()))
        }
        assertNull(scope.limit(owner, list))
        scope.during(owner, SIDEBAR_RECENT_COUNT_DEFAULT) { assertNull(scope.limit(owner, list)) }
    }

    @Test fun nestedFailureRestoresOuterAndClearsThreadState() {
        scope.during(owner, 0) {
            assertEquals(2, scope.limit(owner, list))
            list.add(3)
            val result = runCatching {
                scope.during(owner, 1) {
                    assertEquals(4, scope.limit(owner, list))
                    error("host exception")
                }
            }
            assertTrue(result.exceptionOrNull() is IllegalStateException)
            assertEquals(2, scope.limit(owner, list))
        }
        assertNull(scope.limit(owner, list))
    }
}

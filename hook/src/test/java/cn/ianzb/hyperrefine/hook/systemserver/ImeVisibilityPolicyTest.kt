package cn.ianzb.hyperrefine.hook.systemserver

import cn.ianzb.hyperrefine.hook.sogou.FullImeListKeys
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ImeVisibilityPolicyTest {

    private val targetImes = setOf(FullImeListKeys.TARGET_IME)

    @Test
    fun imeQueryAllowedOnlyForTargetImeQueryingRealImeTarget() {
        assertEquals("com.sohu.inputmethod.sogou.xiaomi", FullImeListKeys.TARGET_IME)
        assertEquals("android.view.InputMethod", ImeVisibilityPolicy.IME_SERVICE_ACTION)
        assertTrue(
            ImeVisibilityPolicy.shouldAllowImeQuery(
                queryingPkg = FullImeListKeys.TARGET_IME,
                targetPkg = "com.example.otherime",
                targetDeclaresImeService = true,
                allowedQueryPackages = targetImes,
            ),
        )
    }

    @Test
    fun imeQueryRejectedWhenCallerNotTargetImeOrTargetNotIme() {
        assertFalse(
            ImeVisibilityPolicy.shouldAllowImeQuery(
                queryingPkg = "com.example.normalapp",
                targetPkg = "com.example.otherime",
                targetDeclaresImeService = true,
                allowedQueryPackages = targetImes,
            ),
        )
        assertFalse(
            ImeVisibilityPolicy.shouldAllowImeQuery(
                queryingPkg = FullImeListKeys.TARGET_IME,
                targetPkg = "com.example.notime",
                targetDeclaresImeService = false,
                allowedQueryPackages = targetImes,
            ),
        )
        assertFalse(
            ImeVisibilityPolicy.shouldAllowImeQuery(
                queryingPkg = "com.example.otherime",
                targetPkg = FullImeListKeys.TARGET_IME,
                targetDeclaresImeService = true,
                allowedQueryPackages = targetImes,
            ),
        )
    }

    @Test
    fun imeQueryHandlesNullBlankAndSelfQueriesSafely() {
        assertFalse(
            ImeVisibilityPolicy.shouldAllowImeQuery(
                queryingPkg = null,
                targetPkg = "com.example.ime",
                targetDeclaresImeService = true,
                allowedQueryPackages = targetImes,
            ),
        )
        assertFalse(
            ImeVisibilityPolicy.shouldAllowImeQuery(
                queryingPkg = FullImeListKeys.TARGET_IME,
                targetPkg = null,
                targetDeclaresImeService = true,
                allowedQueryPackages = targetImes,
            ),
        )
        assertFalse(
            ImeVisibilityPolicy.shouldAllowImeQuery(
                queryingPkg = FullImeListKeys.TARGET_IME,
                targetPkg = FullImeListKeys.TARGET_IME,
                targetDeclaresImeService = true,
                allowedQueryPackages = targetImes,
            ),
        )
        assertFalse(
            ImeVisibilityPolicy.shouldAllowImeQuery(
                queryingPkg = "",
                targetPkg = "",
                targetDeclaresImeService = true,
                allowedQueryPackages = targetImes,
            ),
        )
        assertFalse(
            ImeVisibilityPolicy.shouldAllowImeQuery(
                queryingPkg = FullImeListKeys.TARGET_IME,
                targetPkg = "com.example.ime",
                targetDeclaresImeService = true,
                allowedQueryPackages = emptySet(),
            ),
        )
    }
}

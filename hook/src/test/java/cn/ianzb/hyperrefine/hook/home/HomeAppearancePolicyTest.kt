package cn.ianzb.hyperrefine.hook.home

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeAppearancePolicyTest {

    @Test
    fun launcherOnCreateSignatureValidationIsStrict() {
        val expectedParam = String::class.java
        assertTrue(
            HomeLauncherPolicy.isLauncherOnCreateMethodSig(
                listOf(expectedParam),
                java.lang.Void.TYPE,
                expectedParam,
                isAbstract = false,
                isStatic = false,
            ),
        )
        assertFalse(
            HomeLauncherPolicy.isLauncherOnCreateMethodSig(
                listOf(Integer.TYPE),
                java.lang.Void.TYPE,
                expectedParam,
                isAbstract = false,
                isStatic = false,
            ),
        )
        assertFalse(
            HomeLauncherPolicy.isLauncherOnCreateMethodSig(
                emptyList(),
                java.lang.Void.TYPE,
                expectedParam,
                isAbstract = false,
                isStatic = false,
            ),
        )
        assertFalse(
            HomeLauncherPolicy.isLauncherOnCreateMethodSig(
                listOf(expectedParam),
                Integer.TYPE,
                expectedParam,
                isAbstract = false,
                isStatic = false,
            ),
        )
        assertFalse(
            HomeLauncherPolicy.isLauncherOnCreateMethodSig(
                listOf(expectedParam),
                java.lang.Void.TYPE,
                expectedParam,
                isAbstract = true,
                isStatic = false,
            ),
        )
        assertFalse(
            HomeLauncherPolicy.isLauncherOnCreateMethodSig(
                listOf(expectedParam),
                java.lang.Void.TYPE,
                expectedParam,
                isAbstract = false,
                isStatic = true,
            ),
        )
        assertFalse(
            HomeLauncherPolicy.isLauncherOnCreateMethodSig(
                null,
                java.lang.Void.TYPE,
                expectedParam,
                isAbstract = false,
                isStatic = false,
            ),
        )
    }

    @Test
    fun launcherClassNameMustMatchExactly() {
        val target = HomeExtraKeys.LAUNCHER_ACTIVITY
        assertTrue(HomeLauncherPolicy.shouldInterceptForLauncher(target))
        assertFalse(HomeLauncherPolicy.shouldInterceptForLauncher("$target\$Inner"))
        assertFalse(HomeLauncherPolicy.shouldInterceptForLauncher("com.miui.home.launcher.Launcher2"))
        assertFalse(HomeLauncherPolicy.shouldInterceptForLauncher("com.android.settings.Settings"))
        assertFalse(HomeLauncherPolicy.shouldInterceptForLauncher(null))
    }

    @Test
    fun appearanceModeReplacesOnlyNightMaskBits() {
        val baseUiMode = 0x0103 or 0x20 // nightYes + type car (0x03) + higher bit
        val light = HomeLauncherPolicy.resolveUiMode(baseUiMode, HomeExtraKeys.APPEARANCE_LIGHT)
        assertEquals(0x10, light and 0x30)
        assertEquals(baseUiMode and 0x30.inv(), light and 0x30.inv())

        val dark = HomeLauncherPolicy.resolveUiMode(baseUiMode and 0x30.inv(), HomeExtraKeys.APPEARANCE_DARK)
        assertEquals(0x20, dark and 0x30)
        assertEquals(baseUiMode and 0x30.inv(), dark and 0x30.inv())
    }

    @Test
    fun appearanceFollowAndUnknownModePassThroughUnchanged() {
        val uiMode = 0x0103 or 0x20
        assertEquals(uiMode, HomeLauncherPolicy.resolveUiMode(uiMode, HomeExtraKeys.APPEARANCE_FOLLOW))
        assertEquals(uiMode, HomeLauncherPolicy.resolveUiMode(uiMode, "system"))
        assertEquals(uiMode, HomeLauncherPolicy.resolveUiMode(uiMode, null))
        assertEquals(uiMode, HomeLauncherPolicy.resolveUiMode(uiMode, ""))
    }
}

package cn.ianzb.hyperrefine.hook.systemserver

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeformJumpPolicyTest {

    private fun config(
        master: Boolean = true,
        share: Boolean = false,
        mode: String = SystemServerExtraKeys.FREEFORM_JUMP_MODE_SCENE,
        packages: Set<String> = emptySet(),
    ) = FreeformJumpConfig(
        masterEnabled = master,
        shareEnabled = share,
        defaultMode = mode,
        defaultPackages = packages,
    )

    @Test
    fun masterSwitchGatesEverythingIncludingMarker() {
        assertFalse(
            FreeformJumpPolicy.shouldOpenInFreeForm(
                action = FreeformJumpPolicy.ACTION_VIEW,
                targetPkg = "com.example.app",
                className = null,
                callingPackage = "com.example.caller",
                hasMarker = true,
                config = config(master = false),
            ),
        )
    }

    @Test
    fun hardBlacklistBlocksTargetEvenWithMarkerOrShare() {
        for (pkg in FreeformJumpPolicy.HARD_TARGET_BLACKLIST) {
            assertFalse(
                FreeformJumpPolicy.shouldOpenInFreeForm(
                    action = "android.intent.action.SEND",
                    targetPkg = pkg,
                    className = null,
                    callingPackage = "com.example.caller",
                    hasMarker = true,
                    config = config(share = true, mode = SystemServerExtraKeys.FREEFORM_JUMP_MODE_ALL),
                ),
            )
        }
    }

    @Test
    fun blankTargetIsNeverOpened() {
        assertFalse(FreeformJumpPolicy.shouldOpenInFreeForm(null, null, null, "a.b", true, config(share = true)))
        assertFalse(FreeformJumpPolicy.shouldOpenInFreeForm(null, "", null, "a.b", true, config()))
    }

    @Test
    fun markerOpensTargetWhenMasterOnRegardlessOfDefaultMode() {
        assertTrue(
            FreeformJumpPolicy.shouldOpenInFreeForm(
                action = null,
                targetPkg = "com.example.browser",
                className = "com.example.browser.Main",
                callingPackage = "com.miui.contentextension",
                hasMarker = true,
                config = config(mode = SystemServerExtraKeys.FREEFORM_JUMP_MODE_SCENE),
            ),
        )
    }

    @Test
    fun shareSceneMatchesCrossAppSendInstallerAndWechatStub() {
        val cfg = config(share = true)
        assertTrue(
            FreeformJumpPolicy.shouldOpenInFreeForm(
                "android.intent.action.SEND", "com.b.app", "com.b.app.Share", "com.a.app", false, cfg,
            ),
        )
        assertTrue(
            FreeformJumpPolicy.shouldOpenInFreeForm(
                "android.intent.action.VIEW",
                "com.miui.packageinstaller",
                "com.miui.packageinstaller.NewPackageInstallerActivity",
                "com.a.app",
                false,
                cfg,
            ),
        )
        assertTrue(
            FreeformJumpPolicy.shouldOpenInFreeForm(
                "android.intent.action.VIEW",
                "com.tencent.mm",
                "com.tencent.mm.plugin.base.stub.WXEntryActivity",
                "com.a.app",
                false,
                cfg,
            ),
        )
    }

    @Test
    fun shareSceneExcludesSamePackageScreenshotCallerAndUnrelatedActivity() {
        val cfg = config(share = true)
        assertFalse(
            FreeformJumpPolicy.shouldOpenInFreeForm(
                "android.intent.action.SEND", "com.a.app", null, "com.a.app", false, cfg,
            ),
        )
        assertFalse(
            FreeformJumpPolicy.shouldOpenInFreeForm(
                "android.intent.action.SEND", "com.b.app", null, "com.miui.screenshot", false, cfg,
            ),
        )
        assertFalse(
            FreeformJumpPolicy.shouldOpenInFreeForm(
                "android.intent.action.VIEW", "com.b.app", "com.b.app.Main", "com.a.app", false, cfg,
            ),
        )
    }

    @Test
    fun shareSwitchOffDoesNotTriggerShareScenes() {
        assertFalse(
            FreeformJumpPolicy.shouldOpenInFreeForm(
                "android.intent.action.SEND", "com.b.app", null, "com.a.app", false, config(share = false),
            ),
        )
    }

    @Test
    fun selectedModeOpensOnlyListedCrossAppTargets() {
        val cfg = config(
            mode = SystemServerExtraKeys.FREEFORM_JUMP_MODE_SELECTED,
            packages = setOf("com.b.app"),
        )
        assertTrue(FreeformJumpPolicy.shouldOpenInFreeForm("android.intent.action.SEND", "com.b.app", null, "com.a.app", false, cfg))
        assertFalse(FreeformJumpPolicy.shouldOpenInFreeForm("android.intent.action.VIEW", "com.c.app", null, "com.a.app", false, cfg))
        assertFalse(FreeformJumpPolicy.shouldOpenInFreeForm("android.intent.action.VIEW", "com.b.app", null, "com.b.app", false, cfg))
    }

    @Test
    fun allModeOpensCrossAppViewAndMainExceptBlacklistedCallersAndTargets() {
        val cfg = config(mode = SystemServerExtraKeys.FREEFORM_JUMP_MODE_ALL)
        assertTrue(FreeformJumpPolicy.shouldOpenInFreeForm(FreeformJumpPolicy.ACTION_VIEW, "com.b.app", null, "com.a.app", false, cfg))
        assertTrue(FreeformJumpPolicy.shouldOpenInFreeForm(FreeformJumpPolicy.ACTION_MAIN, "com.b.app", null, "com.a.app", false, cfg))
        assertFalse(FreeformJumpPolicy.shouldOpenInFreeForm("android.intent.action.SEND", "com.b.app", null, "com.a.app", false, cfg))
        assertFalse(FreeformJumpPolicy.shouldOpenInFreeForm(FreeformJumpPolicy.ACTION_VIEW, "com.b.app", null, "com.miui.home", false, cfg))
        assertFalse(FreeformJumpPolicy.shouldOpenInFreeForm(FreeformJumpPolicy.ACTION_VIEW, "com.b.app", null, "android", false, cfg))
        assertFalse(FreeformJumpPolicy.shouldOpenInFreeForm(FreeformJumpPolicy.ACTION_VIEW, "com.android.settings", null, "com.a.app", false, cfg))
        assertFalse(FreeformJumpPolicy.shouldOpenInFreeForm(FreeformJumpPolicy.ACTION_VIEW, "com.b.app", null, "com.b.app", false, cfg))
    }
}

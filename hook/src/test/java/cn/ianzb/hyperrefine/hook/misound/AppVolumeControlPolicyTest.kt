package cn.ianzb.hyperrefine.hook.misound

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppVolumeControlPolicyTest {

    private val sysuiUid = 10123
    private val sysuiPackages = listOf("android", "com.android.systemui")

    @Test
    fun systemUiAndModuleAreTrustedWhenUidOwnsTheirPackage() {
        assertTrue(AppVolumeControlPolicy.isTrustedSender(sysuiUid, sysuiPackages))
        assertTrue(
            AppVolumeControlPolicy.isTrustedSender(
                10456,
                listOf("cn.ianzb.hyperrefine"),
            ),
        )
        assertTrue(
            AppVolumeControlPolicy.isTrustedSender(
                1000,
                listOf("android", "com.android.systemui", "com.android.settings"),
            ),
        )
    }

    @Test
    fun senderIdentityIsRequiredAndCannotBeSpoofedByDeclaredSource() {
        assertFalse(AppVolumeControlPolicy.isTrustedSender(-1, sysuiPackages))
        assertFalse(AppVolumeControlPolicy.isTrustedSender(10123, null))
        assertFalse(AppVolumeControlPolicy.isTrustedSender(10123, emptyList()))
        assertFalse(AppVolumeControlPolicy.isTrustedSender(10123, listOf("  ")))
        assertFalse(AppVolumeControlPolicy.isTrustedSender(10123, listOf("com.example.app")))
        assertFalse(
            AppVolumeControlPolicy.isValidSetVolumeRequest(
                senderUid = -1,
                senderPackages = sysuiPackages,
                packageName = "com.example.music",
                targetUid = 10200,
                volume = 0.5f,
            ),
        )
        assertFalse(
            AppVolumeControlPolicy.isValidSetVolumeRequest(
                senderUid = 10124,
                senderPackages = listOf("com.android.systemui.evil"),
                packageName = "com.example.music",
                targetUid = 10200,
                volume = 0.5f,
            ),
        )
    }

    @Test
    fun volumeRequestValidatesPackageUidAndRange() {
        assertTrue(
            AppVolumeControlPolicy.isValidSetVolumeRequest(
                sysuiUid,
                sysuiPackages,
                "com.example.music",
                10200,
                0f,
            ),
        )
        assertTrue(
            AppVolumeControlPolicy.isValidSetVolumeRequest(
                sysuiUid,
                sysuiPackages,
                "com.example.music",
                10200,
                1f,
            ),
        )
        assertFalse(
            AppVolumeControlPolicy.isValidSetVolumeRequest(
                sysuiUid, sysuiPackages, null, 10200, 0.5f,
            ),
        )
        assertFalse(
            AppVolumeControlPolicy.isValidSetVolumeRequest(
                sysuiUid, sysuiPackages, "com.example.music;id", 10200, 0.5f,
            ),
        )
        assertFalse(
            AppVolumeControlPolicy.isValidSetVolumeRequest(
                sysuiUid, sysuiPackages, "not_a_package", 10200, 0.5f,
            ),
        )
        assertFalse(
            AppVolumeControlPolicy.isValidSetVolumeRequest(
                sysuiUid, sysuiPackages, "com.example.music", -1, 0.5f,
            ),
        )
        assertFalse(
            AppVolumeControlPolicy.isValidSetVolumeRequest(
                sysuiUid, sysuiPackages, "com.example.music", 10200, -0.01f,
            ),
        )
        assertFalse(
            AppVolumeControlPolicy.isValidSetVolumeRequest(
                sysuiUid, sysuiPackages, "com.example.music", 10200, 1.01f,
            ),
        )
        assertFalse(
            AppVolumeControlPolicy.isValidSetVolumeRequest(
                sysuiUid, sysuiPackages, "com.example.music", 10200, Float.NaN,
            ),
        )
        assertFalse(
            AppVolumeControlPolicy.isValidSetVolumeRequest(
                sysuiUid, sysuiPackages, "com.example.music", 10200, Float.POSITIVE_INFINITY,
            ),
        )
    }
}

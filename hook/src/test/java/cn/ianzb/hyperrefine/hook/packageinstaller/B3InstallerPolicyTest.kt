package cn.ianzb.hyperrefine.hook.packageinstaller

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class B3InstallerPolicyTest {

    @Test
    fun reviewHintMatchesTrimmedTargetText() {
        assertTrue(
            B3InstallerPolicy.matchesReviewHint(
                listOf("其他提示", "此应用未经小米安全审核，请谨慎安装"),
                "  未经小米安全审核  ",
            ),
        )
        assertFalse(B3InstallerPolicy.matchesReviewHint(listOf("此应用未经小米安全审核"), "  "))
        assertFalse(B3InstallerPolicy.matchesReviewHint(listOf("此应用未经小米安全审核"), null))
        assertFalse(B3InstallerPolicy.matchesReviewHint(listOf(null, "其他提示"), "未经小米安全审核"))
        assertTrue(B3InstallerPolicy.matchesReviewHint(listOf(null, "abc"), "b"))
        assertFalse(B3InstallerPolicy.matchesReviewHint(emptyList(), "abc"))
    }

    @Test
    fun formatMoreApkInfoWithAllFields() {
        val snapshot = B3ApkInfoSnapshot(
            packageName = "com.example.app",
            versionName = "1.2.3",
            versionCode = 123,
            installedVersionName = "1.2.0",
            installedVersionCode = 120,
            fileSize = 2048L,
            fileSizeText = "2.00 MB",
            targetSdk = 35,
            abi = "arm64-v8a",
            signatureSha256 = "abcdef",
            splitCount = 3,
            is32Bit = true,
        )
        val expected = listOf(
            "包名：com.example.app",
            "版本：1.2.3 (123)",
            "已安装版本：1.2.0 (120)",
            "大小：2.00 MB",
            "目标 SDK：35",
            "架构：arm64-v8a / 32 位",
            "分包数量：3",
            "签名 SHA-256：abcdef",
        ).joinToString("\n")
        assertEquals(expected, B3InstallerPolicy.formatMoreApkInfo(snapshot))
    }

    @Test
    fun formatMoreApkInfoOmitsMissingAndTrivialFields() {
        assertEquals("", B3InstallerPolicy.formatMoreApkInfo(B3ApkInfoSnapshot()))

        val minimal = B3ApkInfoSnapshot(
            packageName = "  ",
            versionCode = 7,
            installedVersionCode = 0,
            splitCount = 1,
            is32Bit = false,
            targetSdk = 0,
        )
        assertEquals("版本：7", B3InstallerPolicy.formatMoreApkInfo(minimal))

        val installedOnlyCode = B3ApkInfoSnapshot(installedVersionCode = 5)
        assertEquals("已安装版本：5", B3InstallerPolicy.formatMoreApkInfo(installedOnlyCode))

        val installedOnlyName = B3ApkInfoSnapshot(installedVersionName = " 2.0 ")
        assertEquals("已安装版本：2.0", B3InstallerPolicy.formatMoreApkInfo(installedOnlyName))

        val abiOnly = B3ApkInfoSnapshot(abi = "armeabi-v7a", is32Bit = false)
        assertEquals("架构：armeabi-v7a", B3InstallerPolicy.formatMoreApkInfo(abiOnly))

        val bitOnly = B3ApkInfoSnapshot(is32Bit = true)
        assertEquals("架构：32 位", B3InstallerPolicy.formatMoreApkInfo(bitOnly))
    }

    @Test
    fun formatMoreApkInfoFallsBackToByteSize() {
        assertEquals("大小：512 B", B3InstallerPolicy.formatMoreApkInfo(B3ApkInfoSnapshot(fileSize = 512L)))
        assertEquals("大小：2.0 KB", B3InstallerPolicy.formatMoreApkInfo(B3ApkInfoSnapshot(fileSize = 2048L)))
        assertEquals("大小：1.0 MB", B3InstallerPolicy.formatMoreApkInfo(B3ApkInfoSnapshot(fileSize = 1024L * 1024L)))
        assertEquals("大小：1.5 GB", B3InstallerPolicy.formatMoreApkInfo(B3ApkInfoSnapshot(fileSize = 1610612736L)))
        assertEquals("", B3InstallerPolicy.formatMoreApkInfo(B3ApkInfoSnapshot(fileSize = 0L)))
    }
}

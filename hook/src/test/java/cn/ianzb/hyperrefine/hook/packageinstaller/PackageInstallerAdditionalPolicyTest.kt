package cn.ianzb.hyperrefine.hook.packageinstaller

import java.lang.reflect.Modifier
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageInstallerAdditionalPolicyTest {

    private open class FixtureHintBase
    private class FixtureHintView : FixtureHintBase()

    @Suppress("unused")
    private abstract class FixtureBuilders {
        abstract fun abstractBuilder(): FixtureHintView
        fun concreteBuilder(): FixtureHintView = FixtureHintView()
        fun baseBuilder(): FixtureHintBase = FixtureHintView()
        fun stringBuilder(): String = "other"
        fun voidBuilder() {}
    }

    private fun method(name: String) =
        FixtureBuilders::class.java.declaredMethods.first { it.name == name }

    @Test
    fun acceptsConstructorsCallerFactoriesReturningHintOrBase() {
        val viewClass = FixtureHintView::class.java
        assertTrue(
            PackageInstallerAdditionalPolicy.isEligibleHintBuilder(
                method("concreteBuilder").name,
                method("concreteBuilder").returnType,
                method("concreteBuilder").modifiers,
                viewClass,
            ),
        )
        assertTrue(
            PackageInstallerAdditionalPolicy.isEligibleHintBuilder(
                method("baseBuilder").name,
                method("baseBuilder").returnType,
                method("baseBuilder").modifiers,
                viewClass,
            ),
        )
        assertTrue(
            PackageInstallerAdditionalPolicy.isEligibleHintBuilder(
                "privateFactory",
                FixtureHintView::class.java,
                Modifier.PRIVATE,
                viewClass,
            ),
        )
    }

    @Test
    fun rejectsConstructorsAbstractWrongReturnAndVoidBuilders() {
        val viewClass = FixtureHintView::class.java
        assertFalse(
            PackageInstallerAdditionalPolicy.isEligibleHintBuilder(
                "<init>",
                FixtureHintView::class.java,
                Modifier.PUBLIC,
                viewClass,
            ),
        )
        assertFalse(
            PackageInstallerAdditionalPolicy.isEligibleHintBuilder(
                "<clinit>",
                FixtureHintView::class.java,
                Modifier.STATIC,
                viewClass,
            ),
        )
        assertFalse(
            PackageInstallerAdditionalPolicy.isEligibleHintBuilder(
                method("abstractBuilder").name,
                method("abstractBuilder").returnType,
                method("abstractBuilder").modifiers,
                viewClass,
            ),
        )
        assertFalse(
            PackageInstallerAdditionalPolicy.isEligibleHintBuilder(
                method("stringBuilder").name,
                method("stringBuilder").returnType,
                method("stringBuilder").modifiers,
                viewClass,
            ),
        )
        assertFalse(
            PackageInstallerAdditionalPolicy.isEligibleHintBuilder(
                method("voidBuilder").name,
                method("voidBuilder").returnType,
                method("voidBuilder").modifiers,
                viewClass,
            ),
        )
    }

    @Test
    fun reviewHintMatchesOnlyReviewTextNotOtherHints() {
        assertTrue(
            PackageInstallerAdditionalPolicy.matchesReviewHint(
                listOf("其他提示", "此应用未经小米安全审核，请谨慎安装"),
                "  未经小米安全审核  ",
            ),
        )
        assertFalse(
            PackageInstallerAdditionalPolicy.matchesReviewHint(
                listOf("网络连接失败，请检查网络设置", "重试"),
                "未经小米安全审核",
            ),
        )
    }

    @Test
    fun reviewHintMatchesTrimmedTargetText() {
        assertTrue(
            PackageInstallerAdditionalPolicy.matchesReviewHint(
                listOf("其他提示", "此应用未经小米安全审核，请谨慎安装"),
                "  未经小米安全审核  ",
            ),
        )
        assertFalse(PackageInstallerAdditionalPolicy.matchesReviewHint(listOf("此应用未经小米安全审核"), "  "))
        assertFalse(PackageInstallerAdditionalPolicy.matchesReviewHint(listOf("此应用未经小米安全审核"), null))
        assertFalse(PackageInstallerAdditionalPolicy.matchesReviewHint(listOf(null, "其他提示"), "未经小米安全审核"))
        assertTrue(PackageInstallerAdditionalPolicy.matchesReviewHint(listOf(null, "abc"), "b"))
        assertFalse(PackageInstallerAdditionalPolicy.matchesReviewHint(emptyList(), "abc"))
    }

    @Test
    fun formatMoreApkInfoWithAllFields() {
        val snapshot = InstallerApkInfoSnapshot(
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
        assertEquals(expected, PackageInstallerAdditionalPolicy.formatMoreApkInfo(snapshot))
    }

    @Test
    fun formatMoreApkInfoOmitsMissingAndTrivialFields() {
        assertEquals("", PackageInstallerAdditionalPolicy.formatMoreApkInfo(InstallerApkInfoSnapshot()))

        val minimal = InstallerApkInfoSnapshot(
            packageName = "  ",
            versionCode = 7,
            installedVersionCode = 0,
            splitCount = 1,
            is32Bit = false,
            targetSdk = 0,
        )
        assertEquals("版本：7", PackageInstallerAdditionalPolicy.formatMoreApkInfo(minimal))

        val installedOnlyCode = InstallerApkInfoSnapshot(installedVersionCode = 5)
        assertEquals("已安装版本：5", PackageInstallerAdditionalPolicy.formatMoreApkInfo(installedOnlyCode))

        val installedOnlyName = InstallerApkInfoSnapshot(installedVersionName = " 2.0 ")
        assertEquals("已安装版本：2.0", PackageInstallerAdditionalPolicy.formatMoreApkInfo(installedOnlyName))

        val abiOnly = InstallerApkInfoSnapshot(abi = "armeabi-v7a", is32Bit = false)
        assertEquals("架构：armeabi-v7a", PackageInstallerAdditionalPolicy.formatMoreApkInfo(abiOnly))

        val bitOnly = InstallerApkInfoSnapshot(is32Bit = true)
        assertEquals("架构：32 位", PackageInstallerAdditionalPolicy.formatMoreApkInfo(bitOnly))
    }

    @Test
    fun formatMoreApkInfoFallsBackToByteSize() {
        assertEquals("大小：512 B", PackageInstallerAdditionalPolicy.formatMoreApkInfo(InstallerApkInfoSnapshot(fileSize = 512L)))
        assertEquals("大小：2.0 KB", PackageInstallerAdditionalPolicy.formatMoreApkInfo(InstallerApkInfoSnapshot(fileSize = 2048L)))
        assertEquals("大小：1.0 MB", PackageInstallerAdditionalPolicy.formatMoreApkInfo(InstallerApkInfoSnapshot(fileSize = 1024L * 1024L)))
        assertEquals("大小：1.5 GB", PackageInstallerAdditionalPolicy.formatMoreApkInfo(InstallerApkInfoSnapshot(fileSize = 1610612736L)))
        assertEquals("", PackageInstallerAdditionalPolicy.formatMoreApkInfo(InstallerApkInfoSnapshot(fileSize = 0L)))
    }
}

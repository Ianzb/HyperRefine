package cn.ianzb.hyperrefine.ui.screen.features

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.systemserver.SystemServerExtraKeys
import cn.ianzb.hyperrefine.prefs.OptionSpec
import cn.ianzb.hyperrefine.prefs.OptionType
import cn.ianzb.hyperrefine.prefs.evaluateDependencyIssue
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PackageServiceCatalogTest {

    private val idToName: Map<Int, String> = R.string::class.java.declaredFields
        .filter { it.type == Int::class.javaPrimitiveType }
        .associate { it.getInt(null) to it.name }

    private fun loadStrings(dirName: String): Map<String, String> {
        val base = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
        val dir = File(base, dirName)
        val result = LinkedHashMap<String, String>()
        dir.listFiles { f -> f.isFile && f.extension == "xml" }!!.forEach { file ->
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            val nodes = doc.getElementsByTagName("string")
            for (i in 0 until nodes.length) {
                val el = nodes.item(i)
                val name = el.attributes.getNamedItem("name")?.nodeValue ?: continue
                result[name] = el.textContent
            }
        }
        return result
    }

    private val zhStrings by lazy { loadStrings("values") }
    private val enStrings by lazy { loadStrings("values-en") }

    private fun textOf(id: Int, lang: String = "zh"): String {
        val name = idToName[id] ?: error("Unknown string id $id")
        return (if (lang == "zh") zhStrings else enStrings)[name] ?: error("Missing $name in $lang")
    }

    private fun specOf(key: String): OptionSpec = featureSpecs().first { it.key == key }

    @Test
    fun packageServiceIsStandaloneSubpageUnderSystemFramework() {
        val page = FeatureCatalog[KEY_PACKAGE_SERVICE]
        assertNotNull(page)
        page!!
        assertEquals(R.string.package_service_title, page.titleRes)
        assertEquals(KEY_SYSTEM_FRAMEWORK, page.parentId)
        assertEquals(R.string.package_service_tip, page.headerNoteRes)
        assertEquals("包管理服务", textOf(page.titleRes))
        assertEquals("Package manager service", textOf(page.titleRes, "en"))

        // Must not be gated by packageinstaller app availability.
        assertTrue(FeatureCatalog.availabilityPackages(KEY_PACKAGE_SERVICE).isEmpty())
        assertTrue(page.appPackages.isEmpty())
        assertFalse(page.id == KEY_PACKAGE_INSTALLER)

        // System framework parent surfaces its ARROW entry; installer stays a separate home entry.
        val framework = FeatureCatalog[KEY_SYSTEM_FRAMEWORK]!!
        assertTrue(framework.sections.flatMap { it.specs }.any { it.key == KEY_PACKAGE_SERVICE && it.type == OptionType.ARROW })
        assertEquals(KEY_SYSTEM_FRAMEWORK, FeatureCatalog.ownerOf(KEY_PACKAGE_SERVICE)?.id)
        assertNull(FeatureCatalog[KEY_PACKAGE_INSTALLER]?.parentId)
        assertTrue(FeatureCatalog.isHomeEntry(KEY_PACKAGE_INSTALLER))
    }

    @Test
    fun packageInstallerPageContainsOnlyInstallerScopedOptions() {
        val installer = FeatureCatalog[KEY_PACKAGE_INSTALLER]!!
        assertNull(installer.parentId)
        val keys = installer.sections.flatMap { it.specs }.map { it.key }
        assertFalse(keys.isEmpty())
        assertTrue(keys.all { key -> key !in packageServiceAllKeys })
        assertFalse(SystemServerExtraKeys.SPEED_INSTALL_V2 in keys)
        assertFalse(SystemServerExtraKeys.BYPASS_UNKNOWN_SOURCES in keys)
        assertFalse(SystemServerExtraKeys.PROTECTED_DISABLE_BYPASS in keys)
        for (spec in installer.sections.flatMap { it.specs }) {
            assertTrue(spec.targetPackages.none { it == "system" })
        }

        // Non-package-service system_server switches live on System framework App management page.
        val appMgmt = FeatureCatalog[KEY_APP_MANAGEMENT]!!
        assertEquals(KEY_SYSTEM_FRAMEWORK, appMgmt.parentId)
        val appMgmtKeys = appMgmt.sections.flatMap { it.specs }.map { it.key }
        for (moved in listOf(
            SystemServerExtraKeys.SPEED_INSTALL_V2,
            SystemServerExtraKeys.BYPASS_UNKNOWN_SOURCES,
            SystemServerExtraKeys.PROTECTED_DISABLE_BYPASS,
            SystemServerExtraKeys.PROTECTED_FREEZE_ALLOW,
            SystemServerExtraKeys.PROTECTED_DISABLE_GLOBAL,
        )) {
            assertTrue("$moved should be on app management page", moved in appMgmtKeys)
        }
    }

    @Test
    fun layoutOrderGroupingDefaultsAndDependencyMatchReference() {
        val page = FeatureCatalog[KEY_PACKAGE_SERVICE]!!
        assertEquals(3, page.sections.size)
        assertEquals(R.string.package_service_section_default, page.sections[0].titleRes)
        assertEquals(R.string.package_service_section_expand, page.sections[1].titleRes)
        assertEquals(0, page.sections[2].titleRes)

        assertEquals(
            listOf(
                SystemServerExtraKeys.CORE_PATCH_ENABLE,
                SystemServerExtraKeys.CORE_PATCH_DOWNGR,
                SystemServerExtraKeys.CORE_PATCH_AUTH_CREAK,
                SystemServerExtraKeys.CORE_PATCH_DISABLE_INTEGRITY,
                SystemServerExtraKeys.CORE_PATCH_SHARED_USER,
                SystemServerExtraKeys.CORE_PATCH_DIGEST_CREAK,
                SystemServerExtraKeys.CORE_PATCH_EXACT_SIGNATURE_CHECK,
                SystemServerExtraKeys.CORE_PATCH_USE_PRE_SIGNATURE,
            ),
            page.sections[0].specs.map { it.key },
        )
        assertEquals(
            listOf(
                SystemServerExtraKeys.PMS_BYPASS_LOW_API,
                SystemServerExtraKeys.PMS_DISABLE_PERSISTENT,
                SystemServerExtraKeys.CORE_PATCH_DISABLE_VERIFICATION_AGENT,
                SystemServerExtraKeys.BYPASS_ISOLATION_VIOLATION,
                SystemServerExtraKeys.PMS_ALLOW_SYSTEM_UPDATE,
                SystemServerExtraKeys.CORE_PATCH_BYPASS_MIN_SDK,
                SystemServerExtraKeys.CORE_PATCH_DISABLE_DEVELOPER_VERIFICATION,
                SystemServerExtraKeys.CORE_PATCH_DISABLE_HYPEROS_ADB_INSTALL,
            ),
            page.sections[1].specs.map { it.key },
        )
        assertEquals(
            listOf(SystemServerExtraKeys.CORE_PATCH_UNLOSS_FINGERPRINT),
            page.sections[2].specs.map { it.key },
        )

        val expectedDependencies = mapOf(
            SystemServerExtraKeys.CORE_PATCH_DOWNGR to SystemServerExtraKeys.CORE_PATCH_ENABLE,
            SystemServerExtraKeys.CORE_PATCH_AUTH_CREAK to SystemServerExtraKeys.CORE_PATCH_ENABLE,
            SystemServerExtraKeys.CORE_PATCH_DISABLE_INTEGRITY to SystemServerExtraKeys.CORE_PATCH_ENABLE,
            SystemServerExtraKeys.CORE_PATCH_SHARED_USER to SystemServerExtraKeys.CORE_PATCH_AUTH_CREAK,
            SystemServerExtraKeys.CORE_PATCH_DIGEST_CREAK to SystemServerExtraKeys.CORE_PATCH_ENABLE,
            SystemServerExtraKeys.CORE_PATCH_EXACT_SIGNATURE_CHECK to SystemServerExtraKeys.CORE_PATCH_ENABLE,
            SystemServerExtraKeys.CORE_PATCH_USE_PRE_SIGNATURE to SystemServerExtraKeys.CORE_PATCH_ENABLE,
        )
        for (spec in page.sections.flatMap { it.specs }) {
            assertEquals(OptionType.SWITCH, spec.type)
            assertFalse("defaultBoolean must be false for ${spec.key}", spec.defaultBoolean)
            assertEquals(listOf("system"), spec.targetPackages)
            assertTrue(spec.summaryRes != 0)
            assertEquals("unexpected dependency for ${spec.key}", expectedDependencies[spec.key], spec.dependsOn)
        }
    }

    @Test
    fun masterSwitchDisablesAllRegularChildrenIncludingTransitiveDependency() {
        val specs = featureSpecs().associateBy { it.key }
        val children = listOf(
            SystemServerExtraKeys.CORE_PATCH_DOWNGR,
            SystemServerExtraKeys.CORE_PATCH_AUTH_CREAK,
            SystemServerExtraKeys.CORE_PATCH_DISABLE_INTEGRITY,
            SystemServerExtraKeys.CORE_PATCH_SHARED_USER,
            SystemServerExtraKeys.CORE_PATCH_DIGEST_CREAK,
            SystemServerExtraKeys.CORE_PATCH_EXACT_SIGNATURE_CHECK,
            SystemServerExtraKeys.CORE_PATCH_USE_PRE_SIGNATURE,
        )
        for (key in children) {
            val issue = evaluateDependencyIssue(
                spec = specs.getValue(key),
                findSpec = { specs[it] },
                readBool = { depKey, defaultValue ->
                    when (depKey) {
                        SystemServerExtraKeys.CORE_PATCH_ENABLE -> false
                        SystemServerExtraKeys.CORE_PATCH_AUTH_CREAK -> true
                        else -> defaultValue
                    }
                },
                readString = { _, defaultValue -> defaultValue },
            )
            assertEquals("$key must stay disabled when master is off", SystemServerExtraKeys.CORE_PATCH_ENABLE, issue?.dependencyKey)
        }
        val independent = listOf(
            SystemServerExtraKeys.PMS_BYPASS_LOW_API,
            SystemServerExtraKeys.PMS_DISABLE_PERSISTENT,
            SystemServerExtraKeys.CORE_PATCH_DISABLE_VERIFICATION_AGENT,
            SystemServerExtraKeys.BYPASS_ISOLATION_VIOLATION,
            SystemServerExtraKeys.PMS_ALLOW_SYSTEM_UPDATE,
            SystemServerExtraKeys.CORE_PATCH_BYPASS_MIN_SDK,
            SystemServerExtraKeys.CORE_PATCH_DISABLE_DEVELOPER_VERIFICATION,
            SystemServerExtraKeys.CORE_PATCH_DISABLE_HYPEROS_ADB_INSTALL,
            SystemServerExtraKeys.CORE_PATCH_UNLOSS_FINGERPRINT,
        )
        for (key in independent) {
            assertNull("$key must not depend on the master switch", specs.getValue(key).dependsOn)
        }
    }

    @Test
    fun verbatimStringsMatchReferenceCopyExactly() {
        data class Expected(val key: String, val titleZh: String, val sumZh: String, val titleEn: String, val sumEn: String)

        val expected = listOf(
            Expected(
                SystemServerExtraKeys.CORE_PATCH_ENABLE,
                "启用", "重启以应用更改", "Enable", "Reboot to apply",
            ),
            Expected(
                SystemServerExtraKeys.CORE_PATCH_DOWNGR,
                "允许降级安装应用", "允许应用在安装新版本的情况下直接覆盖安装旧版本",
                "Allow downgrade apps", "Allow downgrade app when the app is at higher version",
            ),
            Expected(
                SystemServerExtraKeys.CORE_PATCH_AUTH_CREAK,
                "禁用软件包管理器签名验证", "关闭安装应用时的签名验证，可以安装被篡改的应用",
                "Disable digest verify", "Disable signature verification when installing the app. Modified apps can be installed.",
            ),
            Expected(
                SystemServerExtraKeys.CORE_PATCH_DISABLE_INTEGRITY,
                "禁用系统完整性校验", "禁止自动恢复被篡改的内容，开启 \"禁用软件包管理器签名验证\" 功能时将默认启用",
                "Disable system integrity checks",
                "Prohibit automatic recovery of modified content. This will be enabled by default when the Disable digest verify feature is enabled.",
            ),
            Expected(
                SystemServerExtraKeys.CORE_PATCH_SHARED_USER,
                "绕过共享用户签名验证", "允许安装与其共享用户签名不同的应用，此功能极度危险，仅在绝对需要时启用",
                "Bypass shared user signature verify",
                "Allow installation of apps that differerent signature from shared user signatures. This feature is somewhat dangerous and should only be enabled when needed.",
            ),
            Expected(
                SystemServerExtraKeys.CORE_PATCH_DIGEST_CREAK,
                "禁用 APK 签名验证", "允许直接覆盖安装同包名不同签名的应用",
                "Disable APK signature verification", "Allow override app with different signatures",
            ),
            Expected(
                SystemServerExtraKeys.CORE_PATCH_EXACT_SIGNATURE_CHECK,
                "禁用分包签名匹配", "禁用分包内多个 APK 间的签名匹配，允许每个 APK 拆分具有不同签名时进行安装，仅在需要时启用",
                "Disable exact signature match",
                "Disables exact signature matching between APKs, allowing installation when each APK split has a different signature. Enable only when absolutely necessary.",
            ),
            Expected(
                SystemServerExtraKeys.CORE_PATCH_USE_PRE_SIGNATURE,
                "安装时始终使用已安装应用的签名", "此功能极度危险，仅在绝对需要时启用",
                "Use installed app signatures",
                "This feature is extremely dangerous and should only be enabled when absolutely necessary",
            ),
            Expected(
                SystemServerExtraKeys.PMS_BYPASS_LOW_API,
                "禁用低 API 校验", "允许安装 TargetSDK 低于 23 的应用",
                "Disable low API check", "Allow install apps with APIs lower than 23",
            ),
            Expected(
                SystemServerExtraKeys.PMS_DISABLE_PERSISTENT,
                "禁用持久性检查", "允许安装声明为持久性的应用",
                "Disable persistent checks", "Allows update persistent apps directly, such as updating the System UI directly.",
            ),
            Expected(
                SystemServerExtraKeys.CORE_PATCH_DISABLE_VERIFICATION_AGENT,
                "禁用安装包验证代理", "如 Play 商店的保护机制",
                "Disable package verification agent", "e.g. Google Play Protection",
            ),
            Expected(
                SystemServerExtraKeys.BYPASS_ISOLATION_VIOLATION,
                "禁用隔离应用检查", "允许第三方应用安装系统应用",
                "Bypass isolation violation", "Allow third-party apps to install system apps",
            ),
            Expected(
                SystemServerExtraKeys.PMS_ALLOW_SYSTEM_UPDATE,
                "允许安装系统应用", "允许在被禁用更新系统应用时安装系统应用",
                "Allow update system apps", "Allow installation of system apps when updating system apps is disabled",
            ),
            Expected(
                SystemServerExtraKeys.CORE_PATCH_BYPASS_MIN_SDK,
                "绕过最低 SDK 版本限制", "允许安装 minSdkVersion 高于当前系统版本的 APK",
                "Bypass minimum SDK version limit",
                "Allow installing APKs that require a newer Android version than the device.",
            ),
            Expected(
                SystemServerExtraKeys.CORE_PATCH_DISABLE_DEVELOPER_VERIFICATION,
                "禁用 Android 开发者验证", "跳过安装应用时的开发者身份验证",
                "Disable Android developer verification",
                "Skip developer verification when installing apps.",
            ),
            Expected(
                SystemServerExtraKeys.CORE_PATCH_DISABLE_HYPEROS_ADB_INSTALL,
                "禁用 HyperOS ADB 安装限制", "跳过 HyperOS 对通过 ADB 安装应用的检查",
                "Disable HyperOS ADB install restrictions",
                "Skip HyperOS checks when installing apps over ADB.",
            ),
            Expected(
                SystemServerExtraKeys.CORE_PATCH_UNLOSS_FINGERPRINT,
                "禁用重置指纹", "也许能解决开启包管理服务部分功能后，重启设备导致指纹被重置的问题，仅供遇到此问题的设备使用",
                "Disable reset fingerprint",
                "May help resolve the issue of fingerprints resetting after reboot when certain package management services are enabled. Intended only for devices affected by this problem.",
            ),
        )

        for (e in expected) {
            val spec = specOf(e.key)
            assertEquals("zh title for ${e.key}", e.titleZh, textOf(spec.titleRes, "zh"))
            assertEquals("zh summary for ${e.key}", e.sumZh, textOf(spec.summaryRes, "zh"))
            assertEquals("en title for ${e.key}", e.titleEn, textOf(spec.titleRes, "en"))
            assertEquals("en summary for ${e.key}", e.sumEn, textOf(spec.summaryRes, "en"))
        }

        assertEquals(
            "此列表下的功能需要在您了解此类功能后再选择性启用，部分选项存在一定危险性，请知悉\n常规选项的功能除总开关外均即时生效，扩展功能无论开关都需要重启才能生效",
            textOf(R.string.package_service_tip, "zh"),
        )
        assertEquals(
            "The features under this list should be enabled selectively only after you understand them; some options carry certain risks, please be aware.\nThe normal options take effect immediately except for the master switch; extended features require a restart to take effect regardless of their switch state.",
            textOf(R.string.package_service_tip, "en"),
        )
        assertEquals("常规", textOf(R.string.package_service_section_default, "zh"))
        assertEquals("Default", textOf(R.string.package_service_section_default, "en"))
        assertEquals("扩展", textOf(R.string.package_service_section_expand, "zh"))
        assertEquals("Expand", textOf(R.string.package_service_section_expand, "en"))
    }

    private companion object {
        val packageServiceAllKeys: Set<String> = setOf(
            SystemServerExtraKeys.CORE_PATCH_ENABLE,
            SystemServerExtraKeys.CORE_PATCH_DOWNGR,
            SystemServerExtraKeys.CORE_PATCH_AUTH_CREAK,
            SystemServerExtraKeys.CORE_PATCH_DISABLE_INTEGRITY,
            SystemServerExtraKeys.CORE_PATCH_SHARED_USER,
            SystemServerExtraKeys.CORE_PATCH_DIGEST_CREAK,
            SystemServerExtraKeys.CORE_PATCH_EXACT_SIGNATURE_CHECK,
            SystemServerExtraKeys.CORE_PATCH_USE_PRE_SIGNATURE,
            SystemServerExtraKeys.PMS_BYPASS_LOW_API,
            SystemServerExtraKeys.PMS_DISABLE_PERSISTENT,
            SystemServerExtraKeys.CORE_PATCH_DISABLE_VERIFICATION_AGENT,
            SystemServerExtraKeys.BYPASS_ISOLATION_VIOLATION,
            SystemServerExtraKeys.PMS_ALLOW_SYSTEM_UPDATE,
            SystemServerExtraKeys.CORE_PATCH_BYPASS_MIN_SDK,
            SystemServerExtraKeys.CORE_PATCH_DISABLE_DEVELOPER_VERIFICATION,
            SystemServerExtraKeys.CORE_PATCH_DISABLE_HYPEROS_ADB_INSTALL,
            SystemServerExtraKeys.CORE_PATCH_UNLOSS_FINGERPRINT,
        )
    }
}

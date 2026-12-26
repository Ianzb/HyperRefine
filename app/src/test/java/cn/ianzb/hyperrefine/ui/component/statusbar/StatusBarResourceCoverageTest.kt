package cn.ianzb.hyperrefine.ui.component.statusbar

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.systemui.statusbar.StatusBarIconRegistry
import cn.ianzb.hyperrefine.ui.component.search.FeatureSearchKeywords
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StatusBarResourceCoverageTest {

    private fun resourceFile(path: String): File =
        listOf(File("src/main/res/$path"), File("app/src/main/res/$path"))
            .firstOrNull { it.isFile }
            ?: error("Resource file not found: $path")

    private fun parseStrings(file: File): Map<String, String> {
        val text = file.readText(Charsets.UTF_8)
        val regex = Regex("""<string\s+name="([^"]+)"[^>]*>(.*?)</string>""", RegexOption.DOT_MATCHES_ALL)
        return regex.findAll(text).associate { match ->
            match.groupValues[1] to match.groupValues[2]
        }
    }

    private fun chineseStrings(): Map<String, String> =
        parseStrings(resourceFile("values/strings.xml")) +
            parseStrings(resourceFile("values/search_keywords.xml"))

    private fun englishStrings(): Map<String, String> =
        parseStrings(resourceFile("values-en/strings.xml")) +
            parseStrings(resourceFile("values-en/search_keywords.xml"))

    private fun resourceName(id: Int): String {
        val fields = R.string::class.java.declaredFields
        val field = fields.firstOrNull { candidate ->
            candidate.isAccessible = true
            candidate.type == Int::class.javaPrimitiveType && candidate.getInt(null) == id
        } ?: error("Unknown string resource id: $id")
        return field.name
    }

    @Test
    fun everyStatusBarComponentHasChineseAndEnglishTitleResources() {
        val chinese = chineseStrings()
        val english = englishStrings()
        val names = StatusBarIconRegistry.components.map { component ->
            assertNotEquals(
                "${component.id} needs an explicit title resource",
                R.string.sb_icon_title,
                componentTitleRes(component.id),
            )
            resourceName(componentTitleRes(component.id))
        }
        assertEquals(StatusBarIconRegistry.components.size, names.toSet().size)
        names.forEach { name ->
            assertTrue("Missing Chinese string $name", !chinese[name].isNullOrBlank())
            assertTrue("Missing English string $name", !english[name].isNullOrBlank())
        }
        listOf(
            "sb_icon_title",
            "sb_icon_custom",
            "sb_icon_custom_summary",
            "sb_icon_drag_hint",
            "sb_icon_preview",
            "sb_icon_preview_light",
            "sb_icon_preview_dark",
            "sb_icon_preview_connected",
            "sb_icon_preview_enabled",
            "sb_icon_preview_data_on",
            "sb_icon_preview_charging",
            "sb_icon_preview_traffic",
            "sb_icon_preview_privacy",
            "sb_icon_preview_notifications",
            "sb_icon_preview_alarm",
            "sb_icon_left",
            "sb_icon_right",
        ).forEach { name ->
            assertTrue("Missing Chinese string $name", !chinese[name].isNullOrBlank())
            assertTrue("Missing English string $name", !english[name].isNullOrBlank())
        }
    }

    @Test
    fun correctedIconNamesKeepChineseAndEnglishInSync() {
        val chinese = chineseStrings()
        val english = englishStrings()
        val expected = mapOf(
            StatusBarIconRegistry.VOLUME to ("静音/振动" to "Silent / vibrate"),
            StatusBarIconRegistry.MICPHONE to ("外接麦克风" to "External microphone"),
            StatusBarIconRegistry.LOCATION to ("正在定位" to "Location in use"),
            StatusBarIconRegistry.SECOND_SPACE to ("分身空间" to "Second space"),
            StatusBarIconRegistry.SOUND_BOX_GROUP to ("全屋播放" to "Whole-house playback"),
            StatusBarIconRegistry.SOUND_BOX_SCREEN to ("有屏音箱" to "Speaker with screen"),
            StatusBarIconRegistry.CAMERA to ("米家摄像头互联" to "Xiaomi Home camera link"),
            StatusBarIconRegistry.HEADSET to ("有线耳机" to "Wired headset"),
            StatusBarIconRegistry.STEREO to ("音箱立体声" to "Stereo speakers"),
            StatusBarIconRegistry.PRIVACY to ("隐私使用提示" to "Privacy indicator"),
            StatusBarIconRegistry.PHONE to ("手机互联" to "Phone link"),
            StatusBarIconRegistry.PAD to ("平板互联" to "Tablet link"),
            StatusBarIconRegistry.PC to ("电脑互联" to "PC link"),
            StatusBarIconRegistry.CAR to ("汽车互联" to "Car link"),
            StatusBarIconRegistry.TV to ("电视互联" to "TV link"),
            StatusBarIconRegistry.PRIVACY_MODE to ("访客模式" to "Guest mode"),
            StatusBarIconRegistry.DIST_COMPUTE to ("算力共享" to "Computing support"),
        )
        expected.forEach { (id, pair) ->
            val name = resourceName(componentTitleRes(id))
            assertEquals(name, pair.first, chinese[name])
            assertEquals(name, pair.second, english[name])
        }
    }

    @Test
    fun dragCopyDescribesLeftSideHandle() {
        val chinese = chineseStrings()
        val english = englishStrings()
        val summaryCn = chinese.getValue("sb_icon_custom_summary")
        assertTrue(summaryCn.contains("左侧"))
        assertFalse(summaryCn.contains("行末"))
        val hintCn = chinese.getValue("sb_icon_drag_hint")
        assertTrue(hintCn.contains("左侧"))
        assertFalse(hintCn.contains("右侧"))
        assertTrue(english.getValue("sb_icon_custom_summary").contains("left", ignoreCase = true))
    }

    @Test
    fun statusBarSearchKeywordsCoverOldNamesAndAliases() {
        assertEquals(R.string.search_kw_225, FeatureSearchKeywords.resourceIdFor(R.string.sb_icon_custom_summary))
        val chinese = chineseStrings().getValue("search_kw_225")
        val english = englishStrings().getValue("search_kw_225")
        listOf(
            "静音", "振动", "麦克风使用中", "外接麦克风", "定位", "GPS",
            "第二空间", "分身空间", "音箱组合", "全屋播放", "音箱屏幕", "有屏音箱",
            "相机", "米家摄像头", "通话静音", "无线耳机", "勿扰", "工作资料", "音箱立体声", "有线耳机",
            "访客模式", "隐私模式", "算力共享", "分布式计算",
        ).forEach { keyword ->
            assertTrue("Missing Chinese search keyword: $keyword", chinese.contains(keyword, ignoreCase = true))
        }
        listOf(
            "mute", "vibrate", "microphone in use", "external microphone", "location services",
            "second space", "speaker group", "speaker with screen", "camera", "mijia camera",
            "call mute", "wireless earbuds", "do not disturb", "work profile",
            "guest mode", "privacy mode", "computing support", "distributed computing",
        ).forEach { keyword ->
            assertTrue("Missing English search keyword: $keyword", english.contains(keyword, ignoreCase = true))
        }
    }
}

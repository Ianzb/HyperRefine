package cn.ianzb.hyperrefine.prefs

import cn.ianzb.hyperrefine.R
import cn.ianzb.hyperrefine.hook.systemserver.SystemServerExtraKeys
import cn.ianzb.hyperrefine.ui.screen.features.featureSpecs
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureCopyPolicyTest {

    private val verbatimPackageServiceKeys: Set<String> = setOf(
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
        SystemServerExtraKeys.CORE_PATCH_UNLOSS_FINGERPRINT,
    )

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
        val name = idToName[id] ?: error("Unknown string resource id $id")
        return (if (lang == "zh") zhStrings else enStrings)[name]
            ?: error("Missing string resource $name in $lang")
    }

    @Test
    fun userRequestedCopyExamplesAreApplied() {
        val expectedTitles = mapOf(
            R.string.hme_ext_home_rotation to "桌面旋转",
            R.string.cc_ext_cc_bri_auto to "亮度图标切换自动亮度",
            R.string.cc_ext_cc_auto_collapse to "磁贴自动收起",
            R.string.cc_ext_cc_hide_edit to "隐藏编辑按钮",
            R.string.sb_ext_sb_double_tap to "双击状态栏空白区域",
            R.string.sb_ext_sb_hide_shot to "截屏时隐藏状态栏",
            R.string.sc_ext_sc_bgm_target to "自定义识曲应用",
            R.string.vol_ext_vol_steps_master to "媒体音量阶数",
            R.string.cc_glass_device_center to "设备中心入口",
            R.string.sc_ext_sc_sim_success to "自动关闭验证提示",
            R.string.app_screenshot_save_to_pictures to "更改截图目录",
            R.string.sc_ext_sc_bubble_settings to "使用小窗推荐列表",
            R.string.app_health_focus_notify_all_apps to "扩展焦点通知",
        )
        for ((id, expected) in expectedTitles) {
            assertEquals("zh title mismatch for ${idToName[id]}", expected, textOf(id))
        }
        assertEquals("Media volume steps", textOf(R.string.vol_ext_vol_steps_master, "en"))
        assertFalse(textOf(R.string.vol_ext_vol_steps_master, "en").startsWith("Allow"))
    }

    @Test
    fun userRequestedCopySummariesMatchImplementation() {
        assertEquals("点击亮度条图标切换自动亮度，不影响拖动", textOf(R.string.cc_ext_cc_bri_auto_summary))
        assertEquals("点击磁贴后自动收起控制中心", textOf(R.string.cc_ext_cc_auto_collapse_summary))
        assertEquals("隐藏控制中心的磁贴编辑入口", textOf(R.string.cc_ext_cc_hide_edit_summary))
        assertEquals("双击状态栏空白区域触发指定动作，默认保持系统行为", textOf(R.string.sb_ext_sb_double_tap_summary))
        assertEquals("截屏时自动隐藏状态栏，截屏完成后自动恢复显示", textOf(R.string.sb_ext_sb_hide_shot_summary))
        assertEquals("自定义媒体音量调节级数，可能导致音量条卡顿或蓝牙音量异常", textOf(R.string.vol_ext_vol_steps_master_summary))
        assertEquals("将新截图保存至 Pictures/Screenshots，可能影响相册分组与同步", textOf(R.string.app_screenshot_save_to_pictures_summary))
    }

    @Test
    fun featureSummariesDoNotLeakImplementationJargonOrMasterSuffixes() {
        val leaked = mutableListOf<String>()
        val tokens = listOf(
            "ro.product", "ro.miui", "ro.config", "Build.VERSION", "Build.DEVICE", "TileSpec", "prefs_key_", "PrefsBridge",
            "报告支持", "返回完整", "返回 true", "返回 false", "返回空", "入参", "门控", "谓词", "Hook", "hook",
            "页面加载时", "加载时默认勾选", "主开关开启时默认勾选", "开启主开关时默认勾选", "不改写", "服务端限制",
            "包可见性", "可见性放行", "归属判定", "任务栈", "音量流", "显示引擎", "着色强度", "降级样式", "显卡驱动",
            "上一项", "下方列表", "下方开关", "ROM 原生", "自绘配色", "S2H",
        )
        val enPatterns = listOf(
            Regex("\\breports?\\b", RegexOption.IGNORE_CASE),
            Regex("\\breturns? (true|false)\\b", RegexOption.IGNORE_CASE),
            Regex("\\bparameters?\\b", RegexOption.IGNORE_CASE),
            Regex("\\bprevious (item|option|switch)\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(option|item) above\\b", RegexOption.IGNORE_CASE),
            Regex("\\b(option) below\\b", RegexOption.IGNORE_CASE),
            Regex("\\bserver-side\\b", RegexOption.IGNORE_CASE),
            Regex("\\btarget SDK\\b", RegexOption.IGNORE_CASE),
            Regex("\\bpage load\\b", RegexOption.IGNORE_CASE),
            Regex("\\bchecked on page load\\b", RegexOption.IGNORE_CASE),
            Regex("\\benabled by default with the master switch\\b", RegexOption.IGNORE_CASE),
            Regex("\\bdefault checked when master\\b", RegexOption.IGNORE_CASE),
            Regex("\\bwhitelist exemption\\b", RegexOption.IGNORE_CASE),
            Regex("\\bcomponent conditions\\b", RegexOption.IGNORE_CASE),
        )
        for (spec in featureSpecs()) {
            val isVerbatimCorePatch = spec.key in verbatimPackageServiceKeys
            if (spec.titleRes != 0) {
                val title = textOf(spec.titleRes)
                if (title.contains("（总开关）")) leaked += "${idToName[spec.titleRes]} -> master suffix"
                val enTitle = textOf(spec.titleRes, "en")
                if (!isVerbatimCorePatch && enTitle.startsWith("Allow")) {
                    leaked += "${idToName[spec.titleRes]} -> English title starts with Allow"
                }
            }
            if (spec.summaryRes == 0) continue
            val s = textOf(spec.summaryRes)
            for (token in tokens) {
                if (s.contains(token)) leaked += "${idToName[spec.summaryRes]} -> $token"
            }
            val sEn = textOf(spec.summaryRes, "en")
            if (!isVerbatimCorePatch && sEn.isNotBlank() && !sEn.endsWith('.')) {
                leaked += "${idToName[spec.summaryRes]} -> English summary missing trailing dot"
            }
            for (re in enPatterns) {
                if (re.containsMatchIn(sEn)) leaked += "${idToName[spec.summaryRes]} -> en ${re.pattern}"
            }
        }
        assertTrue("Copy policy violations left in specs: $leaked", leaked.isEmpty())
    }
}

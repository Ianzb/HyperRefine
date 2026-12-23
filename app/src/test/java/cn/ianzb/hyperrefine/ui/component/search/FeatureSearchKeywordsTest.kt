package cn.ianzb.hyperrefine.ui.component.search

import cn.ianzb.hyperrefine.R
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FeatureSearchKeywordsTest {

    private val idToName: Map<Int, String> = R.string::class.java.declaredFields
        .filter { it.type == Int::class.javaPrimitiveType }
        .associate { it.getInt(null) to it.name }

    private fun loadStringValues(dirName: String): Map<String, String> {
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

    @Test
    fun keywordMappingsPointToNonEmptyZhAndEnStrings() {
        val summaryIds = FeatureSearchKeywords.allSummaryIds()
        assertTrue("expected many keyword entries, got ${summaryIds.size}", summaryIds.size >= 100)
        val zh = loadStringValues("values")
        val en = loadStringValues("values-en")
        for (summaryId in summaryIds) {
            val resId = FeatureSearchKeywords.resourceIdFor(summaryId)
            val name = idToName[resId]
            assertTrue("keyword resource must be search_kw_* (summary=$summaryId)", name?.startsWith("search_kw_") == true)
            val zhText = zh[name]
            val enText = en[name]
            assertTrue("missing zh keyword string $name", !zhText.isNullOrBlank())
            assertTrue("missing en keyword string $name", !enText.isNullOrBlank())
        }
        assertEquals(0, FeatureSearchKeywords.resourceIdFor(0))
    }

    @Test
    fun keywordMatchRanksBelowTitleAndDescriptionAndDoesNotLeakIntoSummary() {
        val query = "重力旋转legacytoken"
        val titleHit = FeatureSearchCandidate(
            key = "title_hit",
            title = "桌面$query",
            breadcrumb = "系统界面",
            description = "普通说明",
            keywords = "旧称",
        )
        val descHit = FeatureSearchCandidate(
            key = "desc_hit",
            title = "桌面旋转",
            breadcrumb = "系统界面",
            description = "支持$query",
            keywords = "",
        )
        val keywordOnlyHit = FeatureSearchCandidate(
            key = "kw_hit",
            title = "桌面旋转",
            breadcrumb = "系统界面",
            description = "允许桌面跟随系统方向旋转",
            keywords = "桌面允许跟随$query legacytoken",
        )
        val results = AppSearchRanking.rank(
            query,
            apps = emptyList(),
            features = listOf(keywordOnlyHit, descHit, titleHit),
        )
        assertEquals(listOf("title_hit", "desc_hit", "kw_hit"), results.map { it.key })
        val kwItem = results.single { it.key == "kw_hit" }
        assertFalse(kwItem.summary.contains("legacytoken"))
        assertFalse(kwItem.summary.contains(query))
        assertEquals("系统界面", kwItem.summary)
    }

    @Test
    fun legacyTitlePhraseStillFindsRenamedFeatureViaKeywords() {
        val candidate = FeatureSearchCandidate(
            key = "hme_ext_home_rotation",
            title = "桌面旋转",
            breadcrumb = "桌面",
            description = "允许桌面跟随系统方向旋转",
            keywords = "桌面允许跟随重力全方向旋转",
        )
        val byLegacyTitle = AppSearchRanking.rank("重力", emptyList(), listOf(candidate))
        assertEquals(1, byLegacyTitle.size)
        assertEquals("桌面旋转", byLegacyTitle.single().title)
        assertFalse(byLegacyTitle.single().summary.contains("重力"))
    }
}

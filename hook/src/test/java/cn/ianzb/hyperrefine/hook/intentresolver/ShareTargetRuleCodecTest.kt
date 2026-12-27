package cn.ianzb.hyperrefine.hook.intentresolver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShareTargetRuleCodecTest {

    @Test
    fun parseKeepsLastValidRulePerPackageAndDropsInvalidLines() {
        val raw = listOf(
            "pkg.a:2",
            "pkg.b:1",
            "pkg.a:0",
            "pkg.hidden:-1",
            "pkg.hidden2:-1",
            "bad:3",
            "pkg.x:101",
            "pkg.y:-2",
            "nocolon",
            "pkg.z:",
            "",
        ).joinToString("\n")

        assertEquals(
            listOf(
                ShareTargetRuleCodec.Rule("pkg.a", 0),
                ShareTargetRuleCodec.Rule("pkg.b", 1),
                ShareTargetRuleCodec.Rule("pkg.hidden", -1),
                ShareTargetRuleCodec.Rule("pkg.hidden2", -1),
            ),
            ShareTargetRuleCodec.parse(raw),
        )
        assertEquals(
            mapOf("pkg.a" to 0, "pkg.b" to 1, "pkg.hidden" to -1, "pkg.hidden2" to -1),
            ShareTargetRuleCodec.parseMap(raw),
        )
        assertTrue(ShareTargetRuleCodec.parse(null).isEmpty())
        assertTrue(ShareTargetRuleCodec.parse("   \n").isEmpty())
    }

    @Test
    fun encodeOrdersRulesAndRoundTrips() {
        val rules = listOf(
            ShareTargetRuleCodec.Rule("pkg.b", 2),
            ShareTargetRuleCodec.Rule("pkg.h1", -1),
            ShareTargetRuleCodec.Rule("pkg.a", 0),
            ShareTargetRuleCodec.Rule("pkg.h2", -1),
            ShareTargetRuleCodec.Rule("bad", 1),
        )
        val encoded = ShareTargetRuleCodec.encode(rules)
        assertEquals("pkg.a:0\npkg.b:2\npkg.h1:-1\npkg.h2:-1", encoded)
        assertEquals(
            mapOf("pkg.a" to 0, "pkg.b" to 2, "pkg.h1" to -1, "pkg.h2" to -1),
            ShareTargetRuleCodec.parseMap(encoded),
        )
        assertEquals(
            encoded,
            ShareTargetRuleCodec.encodeMap(
                mapOf("pkg.b" to 2, "pkg.a" to 0, "pkg.h1" to -1, "pkg.h2" to -1),
            ),
        )
        assertTrue(ShareTargetRuleCodec.isValidEncoded(encoded))
    }

    @Test
    fun validateRejectsEmptyInvalidPackageAndIndexRange() {
        val rules = emptyList<ShareTargetRuleCodec.Rule>()
        assertEquals(ShareTargetRuleCodec.SelectionError.EmptyPackage, ShareTargetRuleCodec.validate(rules, "  ", "0"))
        assertEquals(ShareTargetRuleCodec.SelectionError.InvalidPackage, ShareTargetRuleCodec.validate(rules, "bad", "0"))
        assertEquals(ShareTargetRuleCodec.SelectionError.InvalidPackage, ShareTargetRuleCodec.validate(rules, "1pkg.a", "0"))
        assertEquals(ShareTargetRuleCodec.SelectionError.InvalidIndex, ShareTargetRuleCodec.validate(rules, "pkg.a", "-2"))
        assertEquals(ShareTargetRuleCodec.SelectionError.InvalidIndex, ShareTargetRuleCodec.validate(rules, "pkg.a", "101"))
        assertEquals(ShareTargetRuleCodec.SelectionError.InvalidIndex, ShareTargetRuleCodec.validate(rules, "pkg.a", "abc"))
        assertEquals(ShareTargetRuleCodec.SelectionError.InvalidIndex, ShareTargetRuleCodec.validate(rules, "pkg.a", " "))
        assertNull(ShareTargetRuleCodec.validate(rules, "pkg.a", "-1"))
        assertNull(ShareTargetRuleCodec.validate(rules, "pkg.a", "0"))
        assertNull(ShareTargetRuleCodec.validate(rules, "pkg.a", "100"))
    }

    @Test
    fun validateHandlesDuplicatePackageAndVisibleIndex() {
        val rules = listOf(
            ShareTargetRuleCodec.Rule("pkg.a", 3),
            ShareTargetRuleCodec.Rule("pkg.hidden1", -1),
            ShareTargetRuleCodec.Rule("pkg.hidden2", -1),
        )
        assertEquals(
            ShareTargetRuleCodec.SelectionError.PackageExists("pkg.a"),
            ShareTargetRuleCodec.validate(rules, "pkg.a", "4"),
        )
        assertEquals(
            ShareTargetRuleCodec.SelectionError.IndexOccupied(3, "pkg.a"),
            ShareTargetRuleCodec.validate(rules, "pkg.b", "3"),
        )
        assertNull(ShareTargetRuleCodec.validate(rules, "pkg.hidden3", "-1"))
        assertNull(ShareTargetRuleCodec.validate(rules, "pkg.a", "3", originalPackage = "pkg.a"))
        assertNull(ShareTargetRuleCodec.validate(rules, "pkg.a", "-1", originalPackage = "pkg.a"))

        val withOther = rules + ShareTargetRuleCodec.Rule("pkg.c", 5)
        assertEquals(
            ShareTargetRuleCodec.SelectionError.IndexOccupied(5, "pkg.c"),
            ShareTargetRuleCodec.validate(withOther, "pkg.a", "5", originalPackage = "pkg.a"),
        )
    }

    @Test
    fun validateEnforcesRuleLimit() {
        val rules = (0 until ShareTargetRuleCodec.MAX_RULES).map {
            ShareTargetRuleCodec.Rule("pkg.p$it", it)
        }
        assertEquals(
            ShareTargetRuleCodec.SelectionError.TooMany,
            ShareTargetRuleCodec.validate(rules, "pkg.extra", "-1"),
        )
        assertNull(ShareTargetRuleCodec.validate(rules, "pkg.p0", "0", originalPackage = "pkg.p0"))
    }

    @Test
    fun parseAndEncodeCapAtMaxRules() {
        val many = buildString {
            repeat(ShareTargetRuleCodec.MAX_RULES + 5) { index ->
                append("pkg.p").append(index).append(':').append(index).append('\n')
            }
        }
        val parsed = ShareTargetRuleCodec.parse(many)
        assertEquals(ShareTargetRuleCodec.MAX_RULES, parsed.size)
        assertEquals("pkg.p0", parsed.first().packageName)
        assertFalse(parsed.any { it.packageName == "pkg.p${ShareTargetRuleCodec.MAX_RULES}" })

        val encoded = ShareTargetRuleCodec.encode(
            (0 until ShareTargetRuleCodec.MAX_RULES + 5).map {
                ShareTargetRuleCodec.Rule("pkg.e$it", it)
            },
        )
        assertEquals(ShareTargetRuleCodec.MAX_RULES, encoded.lines().size)
        assertEquals(ShareTargetRuleCodec.MAX_RULES, ShareTargetRuleCodec.parse(encoded).size)
    }

    @Test
    fun validateEditingRenameRejectsPackageTakenByOtherRule() {
        val rules = listOf(
            ShareTargetRuleCodec.Rule("pkg.a", 0),
            ShareTargetRuleCodec.Rule("pkg.b", 1),
        )
        assertEquals(
            ShareTargetRuleCodec.SelectionError.PackageExists("pkg.b"),
            ShareTargetRuleCodec.validate(rules, "pkg.b", "2", originalPackage = "pkg.a"),
        )
        assertNull(
            ShareTargetRuleCodec.validate(rules, "pkg.a", "5", originalPackage = "pkg.a"),
        )
        assertNull(
            ShareTargetRuleCodec.validate(rules, "pkg.c", "2", originalPackage = "pkg.a"),
        )
        // 编辑时保留自身原位置不算占用。
        assertNull(
            ShareTargetRuleCodec.validate(rules, "pkg.b", "1", originalPackage = "pkg.b"),
        )
    }

    @Test
    fun backupValidityAcceptsLosslessRulesAndRejectsConflicts() {
        assertTrue(ShareTargetRuleCodec.isValidEncoded(""))
        assertTrue(ShareTargetRuleCodec.isValidEncoded("  \n "))
        assertTrue(ShareTargetRuleCodec.isValidEncoded("pkg.a:0\npkg.b:100\npkg.h1:-1\npkg.h2:-1"))
        assertTrue(
            ShareTargetRuleCodec.isValidEncoded(
                (0 until ShareTargetRuleCodec.MAX_RULES).joinToString("\n") { "pkg.h$it:-1" },
            ),
        )

        assertFalse(ShareTargetRuleCodec.isValidEncoded("pkg.a:0\npkg.a:1"))
        assertFalse(ShareTargetRuleCodec.isValidEncoded("pkg.a:3\npkg.b:3"))
        assertFalse(ShareTargetRuleCodec.isValidEncoded("pkg.a:101"))
        assertFalse(ShareTargetRuleCodec.isValidEncoded("pkg.a:-2"))
        assertFalse(ShareTargetRuleCodec.isValidEncoded("pkg.a"))
        assertFalse(ShareTargetRuleCodec.isValidEncoded("pkg.a:"))
        assertFalse(ShareTargetRuleCodec.isValidEncoded(":0"))
        assertFalse(ShareTargetRuleCodec.isValidEncoded("bad:0"))
        assertFalse(ShareTargetRuleCodec.isValidEncoded("pkg.a:x"))
        assertFalse(ShareTargetRuleCodec.isValidEncoded("pkg.a:0:1"))
        assertFalse(
            ShareTargetRuleCodec.isValidEncoded(
                (0..ShareTargetRuleCodec.MAX_RULES).joinToString("\n") { "pkg.h$it:-1" },
            ),
        )
        assertFalse(
            ShareTargetRuleCodec.isValidEncoded(
                "a".repeat(ShareTargetRuleCodec.MAX_ENCODED_LENGTH + 1),
            ),
        )
    }
}

package cn.ianzb.hyperrefine.hook.systemui.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PinnedNotificationRuleCodecTest {

    @Test
    fun parseMap_parsesValidRulesAndIgnoresInvalidLines() {
        val raw = """
            com.example.b:20
              com.example.a : 5
            invalid-line
            com.example.neg:-1
            com.1bad:3
            :4
            com.example.missing:
            com.example.a:7
        """.trimIndent()
        val map = PinnedNotificationRuleCodec.parseMap(raw)
        assertEquals(mapOf("com.example.a" to 7, "com.example.b" to 20), map)
    }

    @Test
    fun parse_sortsByPriorityThenPackageAndCapsAtMaxRules() {
        val rules = PinnedNotificationRuleCodec.parse(
            "com.example.b:10\ncom.example.a:10\ncom.example.c:1",
        )
        assertEquals(
            listOf(
                PinnedNotificationRuleCodec.Rule("com.example.c", 1),
                PinnedNotificationRuleCodec.Rule("com.example.a", 10),
                PinnedNotificationRuleCodec.Rule("com.example.b", 10),
            ),
            rules,
        )

        val many = buildString {
            repeat(PinnedNotificationRuleCodec.MAX_RULES + 5) { index ->
                append("com.example.p").append(index).append(':').append(index).append('\n')
            }
        }
        val parsed = PinnedNotificationRuleCodec.parse(many)
        assertEquals(PinnedNotificationRuleCodec.MAX_RULES, parsed.size)
        assertEquals("com.example.p0", parsed.first().packageName)
        assertTrue(parsed.zipWithNext().all { (a, b) -> a.priority <= b.priority })
    }

    @Test
    fun encode_roundTripsThroughParse() {
        val rules = listOf(
            PinnedNotificationRuleCodec.Rule("com.example.b", 20),
            PinnedNotificationRuleCodec.Rule("com.example.a", 5),
            PinnedNotificationRuleCodec.Rule("com.example.a", 99),
            PinnedNotificationRuleCodec.Rule("bad", 1),
            PinnedNotificationRuleCodec.Rule("com.example.c", -2),
        )
        val encoded = PinnedNotificationRuleCodec.encode(rules)
        assertEquals("com.example.a:5\ncom.example.b:20", encoded)
        assertEquals(
            mapOf("com.example.a" to 5, "com.example.b" to 20),
            PinnedNotificationRuleCodec.parseMap(encoded),
        )
        assertEquals(
            encoded,
            PinnedNotificationRuleCodec.encodeMap(mapOf("com.example.b" to 20, "com.example.a" to 5)),
        )
    }

    @Test
    fun encode_capsAtMaxRulesAndDropsDuplicatesAndInvalid() {
        val rules = (0 until PinnedNotificationRuleCodec.MAX_RULES + 5).map {
            PinnedNotificationRuleCodec.Rule("com.example.e$it", it)
        } + PinnedNotificationRuleCodec.Rule("com.example.e0", 999) +
            PinnedNotificationRuleCodec.Rule("com.example.bad", -1)
        val encoded = PinnedNotificationRuleCodec.encode(rules)
        val lines = encoded.lines()
        assertEquals(PinnedNotificationRuleCodec.MAX_RULES, lines.size)
        assertTrue(lines.first().startsWith("com.example.e0:"))
        assertEquals(lines.size, lines.map { it.substringBefore(':') }.distinct().size)
        assertTrue(PinnedNotificationRuleCodec.isValidEncoded(encoded))
    }

    @Test
    fun isValidEncoded_rejectsMalformedAndDuplicates() {
        assertTrue(PinnedNotificationRuleCodec.isValidEncoded(""))
        assertTrue(PinnedNotificationRuleCodec.isValidEncoded("com.example.a:0\ncom.example.b:10"))
        assertFalse(PinnedNotificationRuleCodec.isValidEncoded("com.example.a"))
        assertFalse(PinnedNotificationRuleCodec.isValidEncoded("com.example.a:"))
        assertFalse(PinnedNotificationRuleCodec.isValidEncoded("com.example.a:-1"))
        assertFalse(PinnedNotificationRuleCodec.isValidEncoded("com.example.a:1\ncom.example.a:2"))
        assertFalse(PinnedNotificationRuleCodec.isValidEncoded("x:1"))
        assertFalse(PinnedNotificationRuleCodec.isValidEncoded("com.example.a:1\nnot-valid"))
        assertFalse(PinnedNotificationRuleCodec.isValidEncoded("com.example.a:1".repeat(4000)))
        assertFalse(
            PinnedNotificationRuleCodec.isValidEncoded(
                (0..PinnedNotificationRuleCodec.MAX_RULES).joinToString("\n") { "com.example.p$it:$it" },
            ),
        )
        assertTrue(
            PinnedNotificationRuleCodec.isValidEncoded(
                (0 until PinnedNotificationRuleCodec.MAX_RULES).joinToString("\n") { "com.example.p$it:$it" },
            ),
        )
    }

    @Test
    fun validate_reportsSelectionErrors() {
        val existing = listOf(PinnedNotificationRuleCodec.Rule("com.example.a", 5))
        assertEquals(
            PinnedNotificationRuleCodec.SelectionError.EmptyPackage,
            PinnedNotificationRuleCodec.validate(existing, "  ", "1"),
        )
        assertEquals(
            PinnedNotificationRuleCodec.SelectionError.InvalidPackage,
            PinnedNotificationRuleCodec.validate(existing, "bad", "1"),
        )
        assertEquals(
            PinnedNotificationRuleCodec.SelectionError.InvalidPriority,
            PinnedNotificationRuleCodec.validate(existing, "com.example.b", "x"),
        )
        assertEquals(
            PinnedNotificationRuleCodec.SelectionError.InvalidPriority,
            PinnedNotificationRuleCodec.validate(existing, "com.example.b", "-1"),
        )
        assertEquals(
            PinnedNotificationRuleCodec.SelectionError.PackageExists("com.example.a"),
            PinnedNotificationRuleCodec.validate(existing, "com.example.a", "1"),
        )
        assertNull(PinnedNotificationRuleCodec.validate(existing, "com.example.a", "9", originalPackage = "com.example.a"))
        assertNull(PinnedNotificationRuleCodec.validate(existing, "com.example.b", "9"))
    }

    @Test
    fun validate_enforcesRuleLimitAndAllowsEditingRenameConflictCheck() {
        val full = (0 until PinnedNotificationRuleCodec.MAX_RULES).map {
            PinnedNotificationRuleCodec.Rule("com.example.p$it", it)
        }
        assertEquals(
            PinnedNotificationRuleCodec.SelectionError.TooMany,
            PinnedNotificationRuleCodec.validate(full, "com.example.extra", "0"),
        )
        assertNull(
            PinnedNotificationRuleCodec.validate(full, "com.example.p3", "99", originalPackage = "com.example.p3"),
        )
        // 编辑时目标应用必须未被其他规则占用；重命名为自身不受限制。
        assertEquals(
            PinnedNotificationRuleCodec.SelectionError.PackageExists("com.example.p1"),
            PinnedNotificationRuleCodec.validate(full, "com.example.p1", "0", originalPackage = "com.example.p0"),
        )
        assertNull(
            PinnedNotificationRuleCodec.validate(full, "com.example.p0", "0", originalPackage = "com.example.p0"),
        )
    }
}

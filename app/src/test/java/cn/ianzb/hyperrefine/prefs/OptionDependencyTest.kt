package cn.ianzb.hyperrefine.prefs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OptionDependencyTest {

    private fun switchSpec(
        key: String,
        defaultBoolean: Boolean = false,
        dependsOn: String? = null,
        dependsOnValue: Boolean = true,
        dependsOnValues: Set<String> = emptySet(),
    ) = OptionSpec(
        key = key,
        type = OptionType.SWITCH,
        titleRes = 1,
        defaultBoolean = defaultBoolean,
        dependsOn = dependsOn,
        dependsOnValue = dependsOnValue,
        dependsOnValues = dependsOnValues,
    )

    private fun choiceSpec(key: String, defaultString: String = "") = OptionSpec(
        key = key,
        type = OptionType.DROPDOWN,
        titleRes = 1,
        defaultString = defaultString,
    )

    private fun evaluate(
        spec: OptionSpec,
        specs: Map<String, OptionSpec>,
        bools: Map<String, Boolean> = emptyMap(),
        strings: Map<String, String> = emptyMap(),
    ): DependencyRequirement? = evaluateDependencyIssue(
        spec = spec,
        findSpec = { key -> specs[key] },
        readBool = { key, default -> bools[key] ?: default },
        readString = { key, default -> strings[key] ?: default },
    )

    @Test
    fun followsSatisfiedChainToFirstUnsatisfiedRequirement() {
        val a = switchSpec("a", defaultBoolean = false)
        val b = switchSpec("b", defaultBoolean = true, dependsOn = "a", dependsOnValue = false)
        val c = switchSpec("c", dependsOn = "b", dependsOnValue = true)
        val specs = listOf(a, b, c).associateBy { it.key }

        val issue = evaluate(c, specs, bools = mapOf("b" to true, "a" to true))

        assertEquals(
            DependencyRequirement("a", dependsOnValue = false),
            issue,
        )
    }

    @Test
    fun returnsDirectRequirementWhenDependencyValueMismatches() {
        val master = switchSpec("master", defaultBoolean = false)
        val child = switchSpec("child", dependsOn = "master", dependsOnValue = true)
        val specs = mapOf("master" to master, "child" to child)

        assertEquals(
            DependencyRequirement("master", dependsOnValue = true),
            evaluate(child, specs),
        )
        assertNull(evaluate(child, specs, bools = mapOf("master" to true)))
    }

    @Test
    fun checksAllowedValueDependencies() {
        val choice = choiceSpec("choice", defaultString = "one")
        val target = switchSpec("target", dependsOn = "choice", dependsOnValues = setOf("two", "three"))
        val specs = mapOf("choice" to choice, "target" to target)

        assertEquals(
            DependencyRequirement("choice", dependsOnValues = setOf("two", "three")),
            evaluate(target, specs),
        )
        assertNull(evaluate(target, specs, strings = mapOf("choice" to "two")))
    }

    @Test
    fun missingDependencyAndCyclesDoNotThrowOrBlock() {
        val missing = switchSpec("missing_child", dependsOn = "not_registered")
        assertNull(evaluate(missing, mapOf("missing_child" to missing)))

        val a = switchSpec("a", defaultBoolean = true, dependsOn = "b")
        val b = switchSpec("b", defaultBoolean = true, dependsOn = "a")
        val cycle = mapOf("a" to a, "b" to b)
        assertNull(evaluate(a, cycle, bools = mapOf("a" to true, "b" to true)))
    }
}

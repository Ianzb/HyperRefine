package cn.ianzb.hyperrefine.hook.powerkeeper

import org.junit.Assert.assertEquals
import org.junit.Test

class PreventBatteryWhitelistPolicyTest {

    @Test
    fun singlePackageIsAlwaysAllowed() {
        assertEquals(
            listOf("com.example.single"),
            PreventBatteryWhitelistPolicy.selectAllowedPackages(
                listOf("com.example.single"),
                emptySet(),
            ),
        )
    }

    @Test
    fun batchKeepsOnlyUserNoRestrictPackages() {
        assertEquals(
            listOf("dev.idroid.panel"),
            PreventBatteryWhitelistPolicy.selectAllowedPackages(
                listOf("dev.idroid.panel", "com.android.deskclock"),
                setOf("dev.idroid.panel"),
            ),
        )
        assertEquals(
            listOf("com.example.a", "com.example.b"),
            PreventBatteryWhitelistPolicy.selectAllowedPackages(
                listOf("com.example.a", "com.android.deskclock", "com.example.b"),
                setOf("com.example.a", "com.example.b"),
            ),
        )
    }

    @Test
    fun batchWithoutUserNoRestrictPackagesIsBlocked() {
        assertEquals(
            emptyList<String>(),
            PreventBatteryWhitelistPolicy.selectAllowedPackages(
                listOf("com.android.deskclock", "com.example.system"),
                emptySet(),
            ),
        )
        assertEquals(
            emptyList<String>(),
            PreventBatteryWhitelistPolicy.selectAllowedPackages(
                listOf("com.android.deskclock", "  "),
                setOf("com.example.other"),
            ),
        )
        assertEquals(
            listOf("com.example.other"),
            PreventBatteryWhitelistPolicy.selectAllowedPackages(
                listOf("com.example.other", "  "),
                setOf("com.example.other"),
            ),
        )
    }

    @Test
    fun emptyInputStaysEmpty() {
        assertEquals(
            emptyList<String>(),
            PreventBatteryWhitelistPolicy.selectAllowedPackages(emptyList(), setOf("any")),
        )
    }

    @Test
    fun removeFilterSkipsSystemExceptIdlePackagesOutsideUserWhitelist() {
        assertEquals(
            listOf("com.example.user", "com.example.both"),
            PreventBatteryWhitelistPolicy.selectRemovablePackages(
                packages = listOf(
                    "com.example.user",
                    "com.android.system",
                    "com.example.both",
                    "  ",
                ),
                systemWhitelistExceptIdle = setOf("com.android.system", "com.example.both"),
                userWhitelist = setOf("com.example.both"),
            ),
        )
    }

    @Test
    fun removeFilterKeepsAllPackagesWhenSystemWhitelistIsEmpty() {
        assertEquals(
            listOf("com.example.a", "com.example.b"),
            PreventBatteryWhitelistPolicy.selectRemovablePackages(
                packages = listOf("com.example.a", "com.example.b"),
                systemWhitelistExceptIdle = emptySet(),
                userWhitelist = emptySet(),
            ),
        )
        assertEquals(
            emptyList<String>(),
            PreventBatteryWhitelistPolicy.selectRemovablePackages(
                packages = emptyList(),
                systemWhitelistExceptIdle = setOf("com.android.system"),
                userWhitelist = emptySet(),
            ),
        )
    }
}

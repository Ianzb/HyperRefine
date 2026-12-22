package cn.ianzb.hyperrefine.hook.carlink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExperienceAppsPolicyTest {

    @Test
    fun validatesPackageNamesConservatively() {
        assertTrue(ExperienceAppsPolicy.isValidPackageName("com.example.app"))
        assertTrue(ExperienceAppsPolicy.isValidPackageName("a.B_2.c3"))

        assertFalse(ExperienceAppsPolicy.isValidPackageName(""))
        assertFalse(ExperienceAppsPolicy.isValidPackageName("single"))
        assertFalse(ExperienceAppsPolicy.isValidPackageName("com..app"))
        assertFalse(ExperienceAppsPolicy.isValidPackageName(".com.app"))
        assertFalse(ExperienceAppsPolicy.isValidPackageName("com.app."))
        assertFalse(ExperienceAppsPolicy.isValidPackageName("1com.app"))
        assertFalse(ExperienceAppsPolicy.isValidPackageName("com.1app"))
        assertFalse(ExperienceAppsPolicy.isValidPackageName("com.bad-name"))
        assertFalse(ExperienceAppsPolicy.isValidPackageName("com.bad name"))
        assertFalse(ExperienceAppsPolicy.isValidPackageName("com.bad/app"))
    }

    @Test
    fun parsesPackageListsAcrossSeparatorsAndDeduplicates() {
        val raw = " com.a.one, com.a.two，com.a.one;\ncom.a.three；bad\tcom.a.four com.a.two "
        assertEquals(
            listOf("com.a.one", "com.a.two", "com.a.three", "com.a.four"),
            ExperienceAppsPolicy.parsePackageList(raw),
        )
        assertEquals(emptyList<String>(), ExperienceAppsPolicy.parsePackageList(null))
        assertEquals(emptyList<String>(), ExperienceAppsPolicy.parsePackageList("  , ;\n"))
        assertEquals(
            listOf("com.a.one", "com.a.two"),
            ExperienceAppsPolicy.parsePackageSet(setOf("com.a.one,com.a.two", "bad")),
        )
    }

    @Test
    fun overridesPreferLaterModesAndKeepFirstSeenOrder() {
        val overrides = ExperienceAppsPolicy.overrides(
            mode4 = listOf("com.a.one", "com.a.shared", "bad"),
            mode6 = listOf("com.a.shared", "com.a.two"),
            mode7 = listOf("com.a.two", "com.a.three", "com.a.one"),
        )
        assertEquals(
            listOf("com.a.one", "com.a.shared", "com.a.two", "com.a.three"),
            overrides.keys.toList(),
        )
        assertEquals(7, overrides["com.a.one"])
        assertEquals(6, overrides["com.a.shared"])
        assertEquals(7, overrides["com.a.two"])
        assertEquals(7, overrides["com.a.three"])
        assertTrue(ExperienceAppsPolicy.overrides(emptyList(), emptyList(), emptyList()).isEmpty())
        assertTrue(ExperienceAppsPolicy.isSupportedMode(4))
        assertTrue(ExperienceAppsPolicy.isSupportedMode(6))
        assertTrue(ExperienceAppsPolicy.isSupportedMode(7))
        assertFalse(ExperienceAppsPolicy.isSupportedMode(5))
    }

    @Test
    fun normalPackagesUnionsModesFourAndSixInOrder() {
        assertEquals(
            listOf("com.a.one", "com.a.shared", "com.a.two"),
            ExperienceAppsPolicy.normalPackages(
                listOf("com.a.one", "com.a.shared", "bad"),
                listOf("com.a.shared", "com.a.two", "1bad.pkg"),
            ),
        )
        assertEquals(emptyList<String>(), ExperienceAppsPolicy.normalPackages(emptyList(), emptyList()))
    }

    @Test
    fun mergesOnlyInstalledNewValidPackages() {
        val checked = mutableListOf<String>()
        val merged = ExperienceAppsPolicy.mergeInstalledPackages(
            existing = listOf("com.a.existing"),
            additions = listOf("com.a.new", "com.a.existing", "com.a.missing", "bad", "com.a.new"),
        ) { packageName ->
            checked.add(packageName)
            packageName != "com.a.missing"
        }
        assertEquals(listOf("com.a.existing", "com.a.new"), merged)
        assertFalse("bad" in checked)
        assertEquals(3, checked.size)
    }

    @Test
    fun mergeReturnsNullWhenNothingChanges() {
        assertNull(
            ExperienceAppsPolicy.mergeInstalledPackages(
                existing = listOf("com.a.existing"),
                additions = listOf("com.a.existing", "com.a.missing", "bad"),
            ) { it == "com.a.existing" }
        )
        assertNull(
            ExperienceAppsPolicy.mergeInstalledPackages(
                existing = listOf("com.a.existing"),
                additions = emptyList(),
            ) { true }
        )
        assertNull(
            ExperienceAppsPolicy.mergeInstalledPackages(
                existing = emptyList(),
                additions = listOf("com.a.missing"),
            ) { false }
        )
    }
}

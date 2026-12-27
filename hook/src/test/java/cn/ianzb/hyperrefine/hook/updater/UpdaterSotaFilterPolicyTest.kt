package cn.ianzb.hyperrefine.hook.updater

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterSotaFilterPolicyTest {

    @Test
    fun parsesValidPackageNamesWithMixedSeparators() {
        assertEquals(
            linkedSetOf("com.miui.gallery", "com.miui.weather2", "com.example.app_1"),
            UpdaterSotaFilterPolicy.parsePackages(
                " com.miui.gallery,，com.miui.weather2；\ncom.example.app_1 ; bad ; android ",
            ),
        )
        assertTrue(UpdaterSotaFilterPolicy.parsePackages(null).isEmpty())
        assertTrue(UpdaterSotaFilterPolicy.parsePackages("  ").isEmpty())
        assertTrue(UpdaterSotaFilterPolicy.parsePackages("Gallery, invalid name").isEmpty())
    }

    @Test
    fun filtersOnlyExactBlockedStringEntries() {
        val source = listOf<Any?>("com.miui.gallery", "com.miui.weather2", "com.miui.weather20", null, 12)
        val filtered = UpdaterSotaFilterPolicy.filterPackages(source, setOf("com.miui.gallery"))
        assertEquals(listOf<Any?>("com.miui.weather2", "com.miui.weather20", null, 12), filtered)
        assertNull(UpdaterSotaFilterPolicy.filterPackages(source, emptySet()))
        assertNull(UpdaterSotaFilterPolicy.filterPackages(source, setOf("com.absent")))
    }
}

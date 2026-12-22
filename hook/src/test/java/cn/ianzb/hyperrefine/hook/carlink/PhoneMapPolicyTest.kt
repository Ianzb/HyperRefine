package cn.ianzb.hyperrefine.hook.carlink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class PhoneMapPolicyTest {

    @Test
    fun mapsCarMapPackagesToPhonePackages() {
        assertEquals("com.autonavi.minimap", PhoneMapPolicy.toPhoneMapPackage("com.autonavi.amapauto"))
        assertEquals("com.baidu.BaiduMap", PhoneMapPolicy.toPhoneMapPackage("com.baidu.mapauto"))
        assertEquals("com.baidu.BaiduMap", PhoneMapPolicy.toPhoneMapPackage("com.baidu.naviauto"))
        assertEquals("com.tencent.map", PhoneMapPolicy.toPhoneMapPackage("com.tencent.wecarnavi"))
        assertEquals("com.example.map", PhoneMapPolicy.toPhoneMapPackage("com.example.map"))
    }

    @Test
    fun filtersCarCandidatesOnlyWhenPhoneMapInstalled() {
        val candidates = listOf(
            "com.autonavi.amapauto",
            "com.baidu.mapauto",
            "com.tencent.wecarnavi",
            "com.example.map",
        )
        val installed = setOf("com.autonavi.minimap", "com.baidu.BaiduMap")
        assertEquals(
            listOf("com.tencent.wecarnavi", "com.example.map"),
            PhoneMapPolicy.filterCandidates(candidates) { it in installed },
        )
    }

    @Test
    fun keepsOriginalCandidatesWhenNoPhoneMapAvailable() {
        val candidates = listOf("com.autonavi.amapauto", "com.baidu.naviauto")
        assertSame(candidates, PhoneMapPolicy.filterCandidates(candidates) { false })

        val nonCarCandidates = listOf("com.autonavi.minimap", "com.example.map")
        assertSame(nonCarCandidates, PhoneMapPolicy.filterCandidates(nonCarCandidates) { true })
    }

    @Test
    fun redirectsOnlyWhenPhoneMapMappingIsAvailable() {
        assertEquals(
            "com.autonavi.minimap",
            PhoneMapPolicy.redirectPackage("com.autonavi.amapauto") { it == "com.autonavi.minimap" },
        )
        assertNull(
            PhoneMapPolicy.redirectPackage("com.autonavi.amapauto") { false },
        )
        assertNull(
            PhoneMapPolicy.redirectPackage("com.example.map") { true },
        )
        assertNull(
            PhoneMapPolicy.redirectPackage("com.autonavi.minimap") { true },
        )
    }
}

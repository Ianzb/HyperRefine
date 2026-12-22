package cn.ianzb.hyperrefine.hook.milink

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HpplayPathPolicyTest {

    private val root = "/storage/emulated/0/com.milink.service"

    @Test
    fun blocksOnlyExactTargetDirectoryAndChildren() {
        assertTrue(HpplayPathPolicy.shouldBlockMakeDir(root, root))
        assertTrue(HpplayPathPolicy.shouldBlockMakeDir("$root/", root))
        assertTrue(HpplayPathPolicy.shouldBlockMakeDir("$root/cache/file", root))
        assertTrue(HpplayPathPolicy.shouldBlockMakeDir("$root\\cache\\file", root))
        assertTrue(HpplayPathPolicy.shouldBlockMakeDir("$root/cache", "$root/"))

        assertFalse(HpplayPathPolicy.shouldBlockMakeDir("$root.bak", root))
        assertFalse(HpplayPathPolicy.shouldBlockMakeDir("${root}2", root))
        assertFalse(HpplayPathPolicy.shouldBlockMakeDir("/storage/emulated/0/other/$root", root))
        assertFalse(HpplayPathPolicy.shouldBlockMakeDir("/storage/emulated/0/Download", root))
        assertFalse(HpplayPathPolicy.shouldBlockMakeDir(null, root))
        assertFalse(HpplayPathPolicy.shouldBlockMakeDir("", root))
        assertFalse(HpplayPathPolicy.shouldBlockMakeDir(root, " "))
    }

    @Test
    fun redirectsOnlyRelativeTargetPathsIntoMiuDirectory() {
        assertEquals("MIUI/com.milink.service", HpplayPathPolicy.redirectSplicingPath("com.milink.service"))
        assertEquals("MIUI/com.milink.service/a/b", HpplayPathPolicy.redirectSplicingPath("com.milink.service/a/b"))
        assertEquals(
            "MIUI\\com.milink.service\\a",
            HpplayPathPolicy.redirectSplicingPath("com.milink.service\\a", "\\"),
        )

        assertNull(HpplayPathPolicy.redirectSplicingPath("com.milink.service.bak"))
        assertNull(HpplayPathPolicy.redirectSplicingPath("com.milink.service2/a"))
        assertNull(HpplayPathPolicy.redirectSplicingPath("MIUI/com.milink.service"))
        assertNull(HpplayPathPolicy.redirectSplicingPath("other/com.milink.service"))
        assertNull(HpplayPathPolicy.redirectSplicingPath(""))
        assertNull(HpplayPathPolicy.redirectSplicingPath(null))
    }
}

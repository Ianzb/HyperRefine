package cn.ianzb.hyperrefine.hook.downloads

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class XlDownloadPolicyTest {

    @Test
    fun blocksPathsContainingXlDownloadSegment() {
        assertTrue(XlDownloadPolicy.shouldBlock("/storage/emulated/0/.xlDownload"))
        assertTrue(XlDownloadPolicy.shouldBlock("/sdcard/.xlDownload/temp"))
        assertFalse(XlDownloadPolicy.shouldBlock("/storage/emulated/0/Download/file.apk"))
        assertFalse(XlDownloadPolicy.shouldBlock(null))
        assertFalse(XlDownloadPolicy.shouldBlock(""))
    }
}

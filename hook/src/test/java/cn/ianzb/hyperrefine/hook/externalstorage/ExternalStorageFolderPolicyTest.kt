package cn.ianzb.hyperrefine.hook.externalstorage

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExternalStorageFolderPolicyTest {

    @Test
    fun blockDirectorySignatureOnlyMatchesStringToBoolean() {
        assertTrue(
            StorageFolderPolicy.isBlockDirectoryMethodSig(
                listOf(String::class.java),
                java.lang.Boolean.TYPE,
            ),
        )
        assertFalse(
            StorageFolderPolicy.isBlockDirectoryMethodSig(
                emptyList(),
                java.lang.Boolean.TYPE,
            ),
        )
        assertFalse(
            StorageFolderPolicy.isBlockDirectoryMethodSig(
                listOf(String::class.java, String::class.java),
                java.lang.Boolean.TYPE,
            ),
        )
        assertFalse(
            StorageFolderPolicy.isBlockDirectoryMethodSig(
                listOf(Integer.TYPE),
                java.lang.Boolean.TYPE,
            ),
        )
        assertFalse(
            StorageFolderPolicy.isBlockDirectoryMethodSig(
                listOf(String::class.java),
                Integer.TYPE,
            ),
        )
        assertFalse(
            StorageFolderPolicy.isBlockDirectoryMethodSig(
                listOf(String::class.java),
                java.lang.Void.TYPE,
            ),
        )
        assertFalse(StorageFolderPolicy.isBlockDirectoryMethodSig(null, java.lang.Boolean.TYPE))
    }

    @Test
    fun hookedBlockResultAlwaysReturnsFalse() {
        assertFalse(StorageFolderPolicy.hookedBlockResult())
    }
}

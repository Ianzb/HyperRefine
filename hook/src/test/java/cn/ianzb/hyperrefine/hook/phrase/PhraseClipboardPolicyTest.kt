package cn.ianzb.hyperrefine.hook.phrase

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PhraseClipboardPolicyTest {

    @Test
    fun putsNewModelBeforeExistingModels() {
        val first = Any()
        val second = Any()
        val ordered = PhraseClipboardPolicy.orderedModels(first, listOf(second))
        assertEquals(listOf(first, second), ordered)
    }

    @Test
    fun toleratesMissingModels() {
        val old = Any()
        assertEquals(listOf(old), PhraseClipboardPolicy.orderedModels(null, listOf(old)))
        assertTrue(PhraseClipboardPolicy.orderedModels(null, null).isEmpty())
    }

    @Test
    fun skipsNullEntriesInOldList() {
        val old = Any()
        assertEquals(listOf(old), PhraseClipboardPolicy.orderedModels(null, listOf(null, old, null)))
    }
}

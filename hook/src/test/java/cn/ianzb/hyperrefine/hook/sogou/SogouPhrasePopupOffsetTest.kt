package cn.ianzb.hyperrefine.hook.sogou

import android.view.Gravity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SogouPhrasePopupOffsetTest {
    @Test fun alignedParentDoesNotGetAnExtraInset() {
        assertEquals(1012, phrasePopupY(3200, 2046, 3201, 1034, Gravity.TOP, 1012, 44))
        assertEquals(1012, phrasePopupY(3200, 2046, 3201, 1034, 0, 968, 44))
        assertEquals(0, phrasePopupY(2136, 3110, -1, 1034, Gravity.BOTTOM, 44, 44))
    }

    @Test fun rejectOtherGeometry() {
        assertNull(phrasePopupY(3200, 2046, 1200, 1034, Gravity.TOP, 1012, 44))
        assertNull(phrasePopupY(3200, 2046, 3201, 1034, Gravity.TOP, 1056, 44))
        assertNull(phrasePopupY(3200, 2046, 3201, 1034, Gravity.BOTTOM, 30, 44))
        assertNull(phrasePopupY(3200, 2046, 3201, 1034, Gravity.CENTER_VERTICAL, 0, 44))
        assertNull(phrasePopupY(3200, 2046, 3201, 1034, 0, 1012, 0))
    }
}

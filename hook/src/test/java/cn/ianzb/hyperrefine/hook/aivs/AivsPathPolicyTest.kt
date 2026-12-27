package cn.ianzb.hyperrefine.hook.aivs

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AivsPathPolicyTest {

    @Test
    fun redirectsRelativeRootIntoMiuAivsDirectory() {
        assertEquals(
            "MIUI/AIVS/com.miui.voiceassist",
            AivsPathPolicy.redirectSplicingPath("com.miui.voiceassist"),
        )
        assertEquals(
            "MIUI/AIVS/com.xiaomi.finddevice",
            AivsPathPolicy.redirectSplicingPath("com.xiaomi.finddevice"),
        )
        assertEquals(
            "MIUI/AIVS/com.miui.voiceassist/audio",
            AivsPathPolicy.redirectSplicingPath("com.miui.voiceassist/audio"),
        )
        assertEquals(
            "MIUI\\AIVS\\com.miui.voiceassist\\audio",
            AivsPathPolicy.redirectSplicingPath("com.miui.voiceassist\\audio", "\\"),
        )
        assertEquals(
            "MIUI/AIVS/com.miui.voiceassist/audio",
            AivsPathPolicy.redirectSplicingPath("  com.miui.voiceassist//audio  "),
        )
    }

    @Test
    fun skipsBlankAbsoluteUnsafeAndAlreadyRedirectedPaths() {
        assertNull(AivsPathPolicy.redirectSplicingPath(null))
        assertNull(AivsPathPolicy.redirectSplicingPath(""))
        assertNull(AivsPathPolicy.redirectSplicingPath("   "))
        assertNull(AivsPathPolicy.redirectSplicingPath("/"))
        assertNull(AivsPathPolicy.redirectSplicingPath("/com.miui.voiceassist"))
        assertNull(AivsPathPolicy.redirectSplicingPath("\\com.miui.voiceassist"))
        assertNull(AivsPathPolicy.redirectSplicingPath(".."))
        assertNull(AivsPathPolicy.redirectSplicingPath("com.miui.voiceassist/../other"))
        assertNull(AivsPathPolicy.redirectSplicingPath("."))
        assertNull(AivsPathPolicy.redirectSplicingPath("MIUI/AIVS"))
        assertNull(AivsPathPolicy.redirectSplicingPath("MIUI/AIVS/com.miui.voiceassist/audio"))
        assertNull(AivsPathPolicy.redirectSplicingPath("MIUI\\AIVS\\com.miui.voiceassist", "/"))
    }
}

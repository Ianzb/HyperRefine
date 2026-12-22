package cn.ianzb.hyperrefine.hook.voiceassist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceAssistB3UnlockScreenTranslationBlacklistHookTest {

    @Test
    fun keyAndTargetPackageMatchApprovedItem() {
        assertEquals("b3_voiceassist_unlock_screen_translation_blacklist", VoiceAssistB3Keys.UNLOCK_SCREEN_TRANSLATION_BLACKLIST)
        assertEquals("com.miui.voiceassist", VoiceAssistB3Keys.TARGET_PACKAGE)
        assertEquals(
            VoiceAssistB3Keys.UNLOCK_SCREEN_TRANSLATION_BLACKLIST,
            VoiceAssistB3UnlockScreenTranslationBlacklistHook().key,
        )
        assertEquals(
            "com.xiaomi.voiceassist.ScreenTranslationService",
            VoiceAssistB3UnlockScreenTranslationBlacklistHook.SERVICE_CLASS,
        )
    }

    @Test
    fun emptyBlacklistSetIsEmptyMutableAndFresh() {
        val first = VoiceAssistB3UnlockScreenTranslationBlacklistHook.emptyBlacklistSet()
        val second = VoiceAssistB3UnlockScreenTranslationBlacklistHook.emptyBlacklistSet()
        assertTrue(first.isEmpty())
        assertNotSame(first, second)
        val mutable = first as MutableSet<String>
        mutable.add("com.example.app")
        assertTrue(first.contains("com.example.app"))
        assertTrue(second.isEmpty())
    }

    @Test
    fun containsAnchorOnlyMatchesSetsContainingAnchor() {
        val anchor = VoiceAssistB3UnlockScreenTranslationBlacklistHook.BLACKLIST_ANCHOR
        assertEquals("com.tencent.mm", anchor)
        assertTrue(
            VoiceAssistB3UnlockScreenTranslationBlacklistHook.containsAnchor(setOf("com.tencent.mm"), anchor)
        )
        assertTrue(
            VoiceAssistB3UnlockScreenTranslationBlacklistHook.containsAnchor(
                setOf("com.example.a", "com.tencent.mm"),
                anchor,
            )
        )
        assertFalse(VoiceAssistB3UnlockScreenTranslationBlacklistHook.containsAnchor(emptySet<String>(), anchor))
        assertFalse(VoiceAssistB3UnlockScreenTranslationBlacklistHook.containsAnchor(setOf("com.example.a"), anchor))
        assertFalse(VoiceAssistB3UnlockScreenTranslationBlacklistHook.containsAnchor(listOf("com.tencent.mm"), anchor))
        assertFalse(VoiceAssistB3UnlockScreenTranslationBlacklistHook.containsAnchor(null, anchor))
    }

    @Test
    fun detectsStaticSetFieldOnly() {
        val clazz = FakeService::class.java
        assertTrue(
            VoiceAssistB3UnlockScreenTranslationBlacklistHook.isStaticSetField(clazz.getDeclaredField("BLACKLIST"))
        )
        assertFalse(
            VoiceAssistB3UnlockScreenTranslationBlacklistHook.isStaticSetField(clazz.getDeclaredField("instanceSet"))
        )
        assertFalse(
            VoiceAssistB3UnlockScreenTranslationBlacklistHook.isStaticSetField(clazz.getDeclaredField("NOT_SET"))
        )
    }

    @Test
    fun acceptsExpectedLifecycleShapes() {
        val hook = VoiceAssistB3UnlockScreenTranslationBlacklistHook
        assertTrue(hook.matchesLifecycleShape("onCreate", emptyList(), "void", isStatic = false, isPublic = true))
        assertTrue(
            hook.matchesLifecycleShape(
                "onStartCommand",
                listOf("android.content.Intent", "int", "int"),
                "int",
                isStatic = false,
                isPublic = true,
            )
        )
        assertTrue(
            hook.matchesLifecycleShape(
                "onBind",
                listOf("android.content.Intent"),
                "android.os.IBinder",
                isStatic = false,
                isPublic = true,
            )
        )
    }

    @Test
    fun rejectsUnexpectedLifecycleShapes() {
        val hook = VoiceAssistB3UnlockScreenTranslationBlacklistHook
        assertFalse(
            hook.matchesLifecycleShape(
                "onStartCommand",
                listOf("int", "android.content.Intent", "int"),
                "int",
                isStatic = false,
                isPublic = true,
            )
        )
        assertFalse(
            hook.matchesLifecycleShape(
                "onStartCommand",
                listOf("android.content.Intent", "int", "int"),
                "void",
                isStatic = false,
                isPublic = true,
            )
        )
        assertFalse(hook.matchesLifecycleShape("onCreate", emptyList(), "void", isStatic = true, isPublic = true))
        assertFalse(hook.matchesLifecycleShape("onCreate", emptyList(), "void", isStatic = false, isPublic = false))
        assertFalse(hook.matchesLifecycleShape("onDestroy", emptyList(), "void", isStatic = false, isPublic = true))
        assertFalse(hook.matchesLifecycleShape("onCreate", listOf("int"), "void", isStatic = false, isPublic = true))
    }

    @Test
    fun verifiesLifecycleMethods() {
        val hook = VoiceAssistB3UnlockScreenTranslationBlacklistHook
        hook.verifyLifecycleMethod(FakeService::class.java.getDeclaredMethod("onCreate"))
        assertThrows(IllegalArgumentException::class.java) {
            hook.verifyLifecycleMethod(
                FakeService::class.java.getDeclaredMethod("onCreate", String::class.java)
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            hook.verifyLifecycleMethod(
                FakeService::class.java.getDeclaredMethod("notLifecycle")
            )
        }
        assertThrows(IllegalArgumentException::class.java) {
            hook.verifyLifecycleMethod(
                FakeService::class.java.getDeclaredMethod("staticLifecycle")
            )
        }
    }

    @Test
    fun lifecycleSpecsCoverAllEntrances() {
        val names = VoiceAssistB3UnlockScreenTranslationBlacklistHook.LIFECYCLE_SPECS.map { it.name }
        assertEquals(listOf("onCreate", "onStartCommand", "onBind"), names)
    }

    private class FakeService {
        val instanceSet: Set<String> = setOf("com.tencent.mm")

        fun onCreate() {}

        fun onCreate(arg: String): Boolean = arg.isNotEmpty()

        fun notLifecycle() {}

        companion object {
            @JvmField
            val BLACKLIST: Set<String> = setOf("com.tencent.mm")

            @JvmField
            val NOT_SET: Int = 1

            @JvmStatic
            fun staticLifecycle() {}
        }
    }
}

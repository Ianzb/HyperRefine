package cn.ianzb.hyperrefine.hook.voiceassist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceAssistUnlockScreenTranslationBlacklistHookTest {

    @Test
    fun keyAndTargetPackageMatchApprovedItem() {
        assertEquals("b3_voiceassist_unlock_screen_translation_blacklist", VoiceAssistScreenTranslationKeys.UNLOCK_SCREEN_TRANSLATION_BLACKLIST)
        assertEquals("com.miui.voiceassist", VoiceAssistScreenTranslationKeys.TARGET_PACKAGE)
        assertEquals(
            VoiceAssistScreenTranslationKeys.UNLOCK_SCREEN_TRANSLATION_BLACKLIST,
            VoiceAssistUnlockScreenTranslationBlacklistHook().key,
        )
        assertEquals(
            "com.xiaomi.voiceassist.ScreenTranslationService",
            VoiceAssistUnlockScreenTranslationBlacklistHook.SERVICE_CLASS,
        )
    }

    @Test
    fun emptyBlacklistSetIsEmptyMutableAndFresh() {
        val first = VoiceAssistUnlockScreenTranslationBlacklistHook.emptyBlacklistSet()
        val second = VoiceAssistUnlockScreenTranslationBlacklistHook.emptyBlacklistSet()
        assertTrue(first.isEmpty())
        assertNotSame(first, second)
        val mutable = first as MutableSet<String>
        mutable.add("com.example.app")
        assertTrue(first.contains("com.example.app"))
        assertTrue(second.isEmpty())
    }

    @Test
    fun containsAnchorOnlyMatchesSetsContainingAnchor() {
        val anchor = VoiceAssistUnlockScreenTranslationBlacklistHook.BLACKLIST_ANCHOR
        assertEquals("com.tencent.mm", anchor)
        assertTrue(
            VoiceAssistUnlockScreenTranslationBlacklistHook.containsAnchor(setOf("com.tencent.mm"), anchor)
        )
        assertTrue(
            VoiceAssistUnlockScreenTranslationBlacklistHook.containsAnchor(
                setOf("com.example.a", "com.tencent.mm"),
                anchor,
            )
        )
        assertFalse(VoiceAssistUnlockScreenTranslationBlacklistHook.containsAnchor(emptySet<String>(), anchor))
        assertFalse(VoiceAssistUnlockScreenTranslationBlacklistHook.containsAnchor(setOf("com.example.a"), anchor))
        assertFalse(VoiceAssistUnlockScreenTranslationBlacklistHook.containsAnchor(listOf("com.tencent.mm"), anchor))
        assertFalse(VoiceAssistUnlockScreenTranslationBlacklistHook.containsAnchor(null, anchor))
    }

    @Test
    fun detectsStaticSetFieldOnly() {
        val clazz = FakeService::class.java
        assertTrue(
            VoiceAssistUnlockScreenTranslationBlacklistHook.isStaticSetField(clazz.getDeclaredField("BLACKLIST"))
        )
        assertFalse(
            VoiceAssistUnlockScreenTranslationBlacklistHook.isStaticSetField(clazz.getDeclaredField("instanceSet"))
        )
        assertFalse(
            VoiceAssistUnlockScreenTranslationBlacklistHook.isStaticSetField(clazz.getDeclaredField("NOT_SET"))
        )
    }

    @Test
    fun acceptsExpectedLifecycleShapes() {
        val hook = VoiceAssistUnlockScreenTranslationBlacklistHook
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
        val hook = VoiceAssistUnlockScreenTranslationBlacklistHook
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
        val hook = VoiceAssistUnlockScreenTranslationBlacklistHook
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
        val names = VoiceAssistUnlockScreenTranslationBlacklistHook.LIFECYCLE_SPECS.map { it.name }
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

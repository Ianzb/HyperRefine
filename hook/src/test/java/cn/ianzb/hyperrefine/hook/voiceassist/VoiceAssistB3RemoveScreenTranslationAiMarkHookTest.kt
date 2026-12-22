package cn.ianzb.hyperrefine.hook.voiceassist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceAssistB3RemoveScreenTranslationAiMarkHookTest {

    @Test
    fun keyAndTargetPackageMatchApprovedItem() {
        assertEquals(
            "b3_voiceassist_remove_screen_translation_ai_mark",
            VoiceAssistB3Keys.REMOVE_SCREEN_TRANSLATION_AI_MARK,
        )
        assertEquals("com.miui.voiceassist", VoiceAssistB3Keys.TARGET_PACKAGE)
        assertEquals(
            VoiceAssistB3Keys.REMOVE_SCREEN_TRANSLATION_AI_MARK,
            VoiceAssistB3RemoveScreenTranslationAiMarkHook().key,
        )
    }

    @Test
    fun replacesOnlyExactMarkWhenEnabled() {
        assertEquals(" ", VoiceAssistB3RemoveScreenTranslationAiMarkHook.resolveText("AI 生成", true))
        assertEquals("AI 生成", VoiceAssistB3RemoveScreenTranslationAiMarkHook.resolveText("AI 生成", false))
        assertNull(VoiceAssistB3RemoveScreenTranslationAiMarkHook.resolveText(null, true))
        assertNull(VoiceAssistB3RemoveScreenTranslationAiMarkHook.resolveText(null, false))
    }

    @Test
    fun leavesArbitraryTextUntouched() {
        val samples = listOf("", " ", "AI生成", "AI 生成 ", " AI 生成", "AI 生成中", "普通文本", "AI 生成\n")
        for (sample in samples) {
            assertEquals(sample, VoiceAssistB3RemoveScreenTranslationAiMarkHook.resolveText(sample, true))
            assertEquals(sample, VoiceAssistB3RemoveScreenTranslationAiMarkHook.resolveText(sample, false))
        }
    }

    @Test
    fun acceptsTextConfigShapedClass() {
        VoiceAssistB3RemoveScreenTranslationAiMarkHook.verifyTextConfigClass(FakeTextConfig::class.java)
        val constructors = VoiceAssistB3RemoveScreenTranslationAiMarkHook.textStringConstructors(
            FakeTextConfig::class.java
        )
        assertEquals(2, constructors.size)
        assertTrue(constructors.all { it.parameterTypes[0] == String::class.java })
    }

    @Test
    fun textStringConstructorsIgnoreNonStringFirstParameter() {
        val constructors = VoiceAssistB3RemoveScreenTranslationAiMarkHook.textStringConstructors(
            IntFirstFake::class.java
        )
        val constructor = constructors.single()
        assertEquals(String::class.java, constructor.parameterTypes[0])
        assertEquals(1, constructor.parameterCount)
    }

    @Test
    fun rejectsClassWithMultipleStringFields() {
        assertThrows(IllegalArgumentException::class.java) {
            VoiceAssistB3RemoveScreenTranslationAiMarkHook.verifyTextConfigClass(TwoStringFieldsFake::class.java)
        }
    }

    @Test
    fun rejectsClassWithoutStringFirstConstructor() {
        assertThrows(IllegalArgumentException::class.java) {
            VoiceAssistB3RemoveScreenTranslationAiMarkHook.verifyTextConfigClass(NoStringCtorFake::class.java)
        }
    }

    @Test
    fun rejectsInterface() {
        assertThrows(IllegalArgumentException::class.java) {
            VoiceAssistB3RemoveScreenTranslationAiMarkHook.verifyTextConfigClass(TextConfigInterface::class.java)
        }
    }

    private class FakeTextConfig(val text: String, val alpha: Float) {
        constructor(text: String) : this(text, 1f)

        override fun toString(): String = "TextConfig(text=$text, alpha=$alpha)"
    }

    private class IntFirstFake(val count: Int, val text: String) {
        constructor(text: String) : this(0, text)
    }

    private class TwoStringFieldsFake(val text: String, val label: String)

    private class NoStringCtorFake(val count: Int, val text: String)

    private interface TextConfigInterface {
        val text: String
    }
}

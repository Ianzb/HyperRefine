package cn.ianzb.hyperrefine.hook.miuix

import org.junit.Assert.assertEquals
import org.junit.Test

class SoundRecorderBannerMaterialTest {

    @Test
    fun darkScrimBlendsOverBlackPage() {
        assertEquals(
            0xFF242424.toInt(),
            SoundRecorderBannerMaterial.blendOverOpaque(0x24FFFFFF.toInt(), 0xFF000000.toInt()),
        )
    }

    @Test
    fun lightScrimBlendsOverWhitePage() {
        assertEquals(
            0xFFF0F0F0.toInt(),
            SoundRecorderBannerMaterial.blendOverOpaque(0x0F000000, 0xFFFFFFFF.toInt()),
        )
    }

    @Test
    fun opaqueAndTransparentScrimsPassThrough() {
        assertEquals(
            0xFF123456.toInt(),
            SoundRecorderBannerMaterial.blendOverOpaque(0xFF123456.toInt(), 0xFFFFFFFF.toInt()),
        )
        assertEquals(
            0xFF000000.toInt(),
            SoundRecorderBannerMaterial.blendOverOpaque(0x00123456, 0xFF000000.toInt()),
        )
    }

    @Test
    fun halfTransparentScrimUsesChannels() {
        assertEquals(
            0xFF7F7FFF.toInt(),
            SoundRecorderBannerMaterial.blendOverOpaque(0x800000FF.toInt(), 0xFFFFFFFF.toInt()),
        )
    }
}

package cn.ianzb.hyperrefine.hook.volume

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaVolumeStepsExtraPolicyTest {

    private class SystemPropertiesStub {
        companion object {
            @JvmStatic
            fun getInt(key: String, defaultValue: Int): Int = defaultValue + key.length
        }

        fun getInt(key: String, defaultValue: Long): Long = defaultValue + key.length
    }

    private class InstancePropStub {
        fun getInt(key: String, defaultValue: Int): Int = defaultValue + key.length
    }

    private class VolumeUtilsStub {
        fun getMEDIA_VOL_STEPS(): Int = 15
    }

    private class VolumeUtilsWrongRetStub {
        fun getMEDIA_VOL_STEPS(): Long = 15L
    }

    @Test
    fun propertyOverride_matchesKeyAndAbove15WithoutCheckingDefaultValue() {
        val prop = MediaVolumeStepsPolicy.PROPERTY_MEDIA_VOL_STEPS
        assertEquals("ro.config.media_vol_steps", prop)
        assertFalse(MediaVolumeStepsPolicy.shouldOverrideProperty(prop, 15))
        assertTrue(MediaVolumeStepsPolicy.shouldOverrideProperty(prop, 16))
        assertTrue(MediaVolumeStepsPolicy.shouldOverrideProperty(prop, 20))
        assertTrue(MediaVolumeStepsPolicy.shouldOverrideProperty(prop, 29))
        assertTrue(MediaVolumeStepsPolicy.shouldOverrideProperty(prop, 30))
        assertFalse(MediaVolumeStepsPolicy.shouldOverrideProperty(prop, 14))
        assertFalse(MediaVolumeStepsPolicy.shouldOverrideProperty(prop, 0))
        assertFalse(MediaVolumeStepsPolicy.shouldOverrideProperty(prop, -1))

        assertFalse(MediaVolumeStepsPolicy.shouldOverrideProperty("ro.config.other", 20))
        assertFalse(MediaVolumeStepsPolicy.shouldOverrideProperty("", 20))
        assertFalse(MediaVolumeStepsPolicy.shouldOverrideProperty(null, 20))
    }

    @Test
    fun pluginComponents_matchVolumeQsAndControlCenterOnly() {
        assertTrue(MediaVolumeStepsPolicy.isSupportedPluginComponent("miui.systemui.volume.VolumeDialogPlugin"))
        assertTrue(MediaVolumeStepsPolicy.isSupportedPluginComponent("miui.systemui.quicksettings.LocalMiuiQSTilePlugin"))
        assertTrue(MediaVolumeStepsPolicy.isSupportedPluginComponent("miui.systemui.controlcenter.MiuiControlCenter"))
        assertFalse(MediaVolumeStepsPolicy.isSupportedPluginComponent("miui.systemui.notification.NotificationStatPluginImpl"))
        assertFalse(MediaVolumeStepsPolicy.isSupportedPluginComponent("miui.systemui.volume.VolumeDialogPlugin2"))
        assertFalse(MediaVolumeStepsPolicy.isSupportedPluginComponent(""))
        assertFalse(MediaVolumeStepsPolicy.isSupportedPluginComponent(null))
    }

    @Test
    fun systemPropertiesGetIntSignatureValidation() {
        val staticGetInt = SystemPropertiesStub::class.java.getDeclaredMethod(
            "getInt",
            String::class.java,
            Int::class.javaPrimitiveType!!,
        )
        assertTrue(MediaVolumeStepsPolicy.isGetIntPropertyMethod(staticGetInt))

        val instanceGetInt = InstancePropStub::class.java.getDeclaredMethod(
            "getInt",
            String::class.java,
            Int::class.javaPrimitiveType!!,
        )
        assertFalse(MediaVolumeStepsPolicy.isGetIntPropertyMethod(instanceGetInt))

        val wrongParam = SystemPropertiesStub::class.java.getDeclaredMethod(
            "getInt",
            String::class.java,
            Long::class.javaPrimitiveType!!,
        )
        assertFalse(MediaVolumeStepsPolicy.isGetIntPropertyMethod(wrongParam))
        assertFalse(MediaVolumeStepsPolicy.isGetIntPropertyMethod(null))
    }

    @Test
    fun volumeUtilsGetterSignatureValidation() {
        val getter = VolumeUtilsStub::class.java.getDeclaredMethod("getMEDIA_VOL_STEPS")
        assertTrue(MediaVolumeStepsPolicy.isGetMediaStepsMethod(getter))

        val wrongReturn = VolumeUtilsWrongRetStub::class.java.getDeclaredMethod("getMEDIA_VOL_STEPS")
        assertFalse(MediaVolumeStepsPolicy.isGetMediaStepsMethod(wrongReturn))

        val instanceGetInt = InstancePropStub::class.java.getDeclaredMethod(
            "getInt",
            String::class.java,
            Int::class.javaPrimitiveType!!,
        )
        assertFalse(MediaVolumeStepsPolicy.isGetMediaStepsMethod(instanceGetInt))
        assertFalse(MediaVolumeStepsPolicy.isGetMediaStepsMethod(null))
    }
}

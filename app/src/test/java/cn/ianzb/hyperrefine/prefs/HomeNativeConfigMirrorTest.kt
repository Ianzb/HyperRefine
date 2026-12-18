package cn.ianzb.hyperrefine.prefs

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

class HomeNativeConfigMirrorTest {

    @Test
    fun renderProducesNativeConfigForEnabledAndDisabled() {
        val enabled = HomeNativeConfigMirror.render(true)
        val disabled = HomeNativeConfigMirror.render(false)
        assertTrue(enabled.contains("home_hide_recents_world_circulate=1\n"))
        assertTrue(disabled.contains("home_hide_recents_world_circulate=0\n"))
        assertFalse(enabled.contains("home_hide_recents_world_circulate=0"))
        assertFalse(disabled.contains("home_hide_recents_world_circulate=1"))
    }

    @Test
    fun deviceProtectedCommandAtomicallyWritesLauncherDeviceProtectedPath() {
        val content = HomeNativeConfigMirror.render(true)
        val command = HomeNativeConfigMirror.deviceProtectedCommand(content)
        val encoded = Base64.getEncoder().encodeToString(content.toByteArray(Charsets.UTF_8))

        org.junit.Assert.assertEquals(
            "/data/user_de/0/com.miui.home/files/hyperrefine-native.conf",
            HomeNativeConfigMirror.DEVICE_PROTECTED_CONFIG_PATH,
        )
        assertTrue(command.contains("cd /data/user_de/0/com.miui.home"))
        assertTrue(command.contains("printf '%s' '$encoded' | base64 -d"))
        assertTrue(command.contains("umask 077"))
        assertTrue(command.contains("owner=\$(stat -c '%u:%g' .)"))
        assertTrue(command.contains("chown \"\$owner\" \"\$tmp\""))
        assertTrue(command.contains("chmod 600 \"\$tmp\""))
        assertTrue(command.contains("mv -fT \"\$tmp\" files/hyperrefine-native.conf"))
        assertTrue(command.contains("restorecon \"files/hyperrefine-native.conf\""))
    }
}

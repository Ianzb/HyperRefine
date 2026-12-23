package cn.ianzb.hyperrefine.hook.systemserver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ServerGmsDozePolicyTest {

    @Test
    fun gmsRelatedIntentCoversFcmGmsPackageNormalAppAndNull() {
        assertTrue(ServerGmsDozePolicy.isGmsRelatedIntent(null, "com.google.android.c2dm.intent.RECEIVE"))
        assertTrue(ServerGmsDozePolicy.isGmsRelatedIntent("com.google.android.gms", "com.google.android.gms.gcm.HEARTBEAT_ALARM"))
        assertTrue(ServerGmsDozePolicy.isGmsRelatedIntent("com.google.android.gms.persistent", null))
        assertFalse(ServerGmsDozePolicy.isGmsRelatedIntent("com.example.normalapp", "com.example.normalapp.SYNC"))
        assertFalse(ServerGmsDozePolicy.isGmsRelatedIntent("com.tencent.mm", "android.intent.action.BOOT_COMPLETED"))
        assertFalse(ServerGmsDozePolicy.isGmsRelatedIntent(null, null))
        assertFalse(ServerGmsDozePolicy.isGmsRelatedIntent("", ""))
    }

    @Test
    fun greezeBroadcastAllowlistIsStrictlyGmsScoped() {
        val fcm = "com.google.android.c2dm.intent.RECEIVE"
        assertTrue(ServerGmsDozePolicy.shouldAllowGreezeBroadcast("com.google.android.gms", "com.example.other", fcm))
        assertTrue(ServerGmsDozePolicy.shouldAllowGreezeBroadcast("com.example.sender", "com.google.android.gms", fcm))
        assertTrue(
            ServerGmsDozePolicy.shouldAllowGreezeBroadcast(
                "com.example.sender",
                "com.google.android.gms",
                "com.google.android.gms.gcm.HEARTBEAT_ALARM",
            ),
        )
        assertFalse(ServerGmsDozePolicy.shouldAllowGreezeBroadcast("com.example.other", "com.example.other", fcm))
        assertFalse(
            ServerGmsDozePolicy.shouldAllowGreezeBroadcast(
                "com.google.android.gms",
                "com.example.other",
                "com.example.other.ACTION",
            ),
        )
        assertFalse(ServerGmsDozePolicy.shouldAllowGreezeBroadcast("com.google.android.gms", "com.google.android.gms", null))
    }

    @Test
    fun broadcastDeferSkipOnlyAppliesToFcmAndHeartbeat() {
        assertTrue(ServerGmsDozePolicy.shouldSkipBroadcastDefer("com.google.android.c2dm.intent.RECEIVE"))
        assertTrue(ServerGmsDozePolicy.shouldSkipBroadcastDefer("com.google.android.gcm.CONNECTED"))
        assertTrue(ServerGmsDozePolicy.shouldSkipBroadcastDefer("com.google.android.gcm.DISCONNECTED"))
        assertFalse(ServerGmsDozePolicy.shouldSkipBroadcastDefer("android.intent.action.BOOT_COMPLETED"))
        assertFalse(ServerGmsDozePolicy.shouldSkipBroadcastDefer("com.tencent.mm.broadcast.SYNC"))
        assertFalse(ServerGmsDozePolicy.shouldSkipBroadcastDefer(null))
    }

    @Test
    fun temporaryExemptionAndWhitelistMergeAreNarrowAndImmutable() {
        assertTrue(ServerGmsDozePolicy.shouldExemptTemporaryPush("com.google.android.gms", "com.google.android.c2dm.intent.RECEIVE"))
        assertFalse(ServerGmsDozePolicy.shouldExemptTemporaryPush("com.example.app", "com.google.android.c2dm.intent.RECEIVE"))
        assertFalse(ServerGmsDozePolicy.shouldExemptTemporaryPush("com.google.android.gms", "com.example.app.SYNC"))
        assertFalse(ServerGmsDozePolicy.shouldExemptTemporaryPush(null, null))

        val original = listOf("com.android.systemui")
        val withoutFlag = ServerGmsDozePolicy.mergeWhitelist(original, flags = 2)
        assertEquals(listOf("com.android.systemui"), withoutFlag)

        val withFlag = ServerGmsDozePolicy.mergeWhitelist(original, flags = 1)
        assertTrue(withFlag.contains("com.google.android.gms"))
        assertTrue(withFlag.contains("com.google.android.gms.persistent"))
        assertEquals(listOf("com.android.systemui"), original)

        val deduped = ServerGmsDozePolicy.mergeWhitelist(withFlag, flags = 1)
        assertEquals(withFlag.size, deduped.size)

        assertEquals(
            2,
            ServerGmsDozePolicy.intentIndexOfTypeNames(
                listOf("android.app.IApplicationThread", "java.lang.String", "android.content.Intent"),
            ),
        )
        assertEquals(-1, ServerGmsDozePolicy.intentIndexOfTypeNames(listOf("java.lang.String", "int")))
    }
}

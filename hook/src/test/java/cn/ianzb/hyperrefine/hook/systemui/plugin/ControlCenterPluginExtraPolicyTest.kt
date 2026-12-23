package cn.ianzb.hyperrefine.hook.systemui.plugin

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlCenterPluginExtraPolicyTest {

    private class EditStub {
        fun available(mode: Boolean): Boolean = mode
        fun available(mode: Int): Int = mode
    }

    private class FieldsStub {
        @JvmField
        var icon: String = "icon"

        companion object {
            @JvmField
            var staticIcon: String = "static"
        }
    }

    private class BrightnessStub {
        fun onBindViewHolder() = Unit
        fun updateIconProgress(progress: Boolean) {
            if (!progress) return
        }
        fun updateIconProgressFloat(progress: Float) = progress
    }

    private class TileSupportStub {
        fun isSupportCarSickness(context: String): Boolean = context.isNotEmpty()
        fun isSupportCarSicknessInt(context: String): Int = context.length
    }

    @Test
    fun editButtonPolicy_matchesComponentsAndValidatesSignature() {
        assertTrue(EditButtonPolicy.isSupportedPluginComponent("miui.systemui.quicksettings.LocalMiuiQSTilePlugin"))
        assertTrue(EditButtonPolicy.isSupportedPluginComponent("miui.systemui.controlcenter.MiuiControlCenter"))
        assertFalse(EditButtonPolicy.isSupportedPluginComponent(null))
        assertFalse(EditButtonPolicy.isSupportedPluginComponent(""))
        assertFalse(EditButtonPolicy.isSupportedPluginComponent("miui.systemui.plugin"))
        assertFalse(EditButtonPolicy.isSupportedPluginComponent("miui.systemui.controlcenter.MiuiControlCenter2"))

        val booleanAvailable = EditStub::class.java.getDeclaredMethod(
            "available",
            Boolean::class.javaPrimitiveType!!,
        )
        assertTrue(EditButtonPolicy.isMethodSignature(booleanAvailable, "available", listOf("boolean"), "boolean"))
        assertFalse(EditButtonPolicy.isMethodSignature(booleanAvailable, "available", listOf("int"), "boolean"))
        assertFalse(EditButtonPolicy.isMethodSignature(booleanAvailable, "available", emptyList(), "boolean"))
        assertFalse(EditButtonPolicy.isMethodSignature(booleanAvailable, "available", listOf("boolean"), "int"))
        assertFalse(EditButtonPolicy.isMethodSignature(booleanAvailable, "onBind", listOf("boolean"), "boolean"))
        assertFalse(EditButtonPolicy.isMethodSignature(null, "available", listOf("boolean"), "boolean"))

        val intAvailable = EditStub::class.java.getDeclaredMethod("available", Int::class.javaPrimitiveType!!)
        assertTrue(EditButtonPolicy.isMethodSignature(intAvailable, "available", listOf("int"), "int"))
        assertFalse(EditButtonPolicy.isMethodSignature(intAvailable, "available", listOf("int"), "boolean"))

        assertFalse(EditButtonPolicy.resolveAvailable(enabled = true, originalAvailable = true))
        assertFalse(EditButtonPolicy.resolveAvailable(enabled = true, originalAvailable = false))
        assertTrue(EditButtonPolicy.resolveAvailable(enabled = false, originalAvailable = true))
        assertFalse(EditButtonPolicy.resolveAvailable(enabled = false, originalAvailable = false))
    }

    @Test
    fun brightnessPolicy_matchesComponentsAndValidatesMembers() {
        assertTrue(BrightnessIconPolicy.isSupportedPluginComponent("miui.systemui.quicksettings.LocalMiuiQSTilePlugin"))
        assertTrue(BrightnessIconPolicy.isSupportedPluginComponent("miui.systemui.controlcenter.MiuiControlCenter"))
        assertFalse(BrightnessIconPolicy.isSupportedPluginComponent("miui.systemui.volume.VolumeDialogPlugin"))
        assertFalse(BrightnessIconPolicy.isSupportedPluginComponent(null))

        val onBind = BrightnessStub::class.java.getDeclaredMethod("onBindViewHolder")
        assertTrue(BrightnessIconPolicy.isMethodSignature(onBind, "onBindViewHolder", emptyList(), "void"))
        assertFalse(BrightnessIconPolicy.isMethodSignature(onBind, "onBindViewHolder", listOf("boolean"), "void"))

        val updateBool = BrightnessStub::class.java.getDeclaredMethod(
            "updateIconProgress",
            Boolean::class.javaPrimitiveType!!,
        )
        assertTrue(BrightnessIconPolicy.isMethodSignature(updateBool, "updateIconProgress", listOf("boolean"), "void"))
        assertFalse(BrightnessIconPolicy.isMethodSignature(updateBool, "updateIconProgress", listOf("float"), "void"))

        val floatMethod = BrightnessStub::class.java.getDeclaredMethod("updateIconProgressFloat", Float::class.javaPrimitiveType!!)
        assertFalse(BrightnessIconPolicy.isMethodSignature(floatMethod, "updateIconProgressFloat", listOf("float"), "void"))
        assertFalse(BrightnessIconPolicy.isMethodSignature(null, "onBindViewHolder", emptyList(), "void"))

        val instanceIcon = FieldsStub::class.java.getDeclaredField("icon")
        val staticIcon = FieldsStub::class.java.getDeclaredField("staticIcon")
        assertTrue(BrightnessIconPolicy.isInstanceFieldNamed(instanceIcon, "icon"))
        assertFalse(BrightnessIconPolicy.isInstanceFieldNamed(instanceIcon, "other"))
        assertFalse(BrightnessIconPolicy.isInstanceFieldNamed(staticIcon, "staticIcon"))
        assertFalse(BrightnessIconPolicy.isInstanceFieldNamed(null, "icon"))
    }

    @Test
    fun brightnessPolicy_clickAttachDecisionMatrix() {
        assertTrue(BrightnessIconPolicy.shouldAttachClickListener(enabled = true, alreadyBound = false))
        assertFalse(BrightnessIconPolicy.shouldAttachClickListener(enabled = true, alreadyBound = true))
        assertFalse(BrightnessIconPolicy.shouldAttachClickListener(enabled = false, alreadyBound = false))
        assertFalse(BrightnessIconPolicy.shouldAttachClickListener(enabled = false, alreadyBound = true))
        assertEquals("autobrightness", BrightnessIconPolicy.AUTOBRIGHTNESS_SPEC)
        assertEquals("android.view.View", BrightnessIconPolicy.ICON_VIEW_CLASS_NAME)
    }

    @Test
    fun brightnessPolicy_clickDetachRestoresOnSwitchOff() {
        assertEquals(1, BrightnessIconPolicy.ICON_ACTION_ATTACH)
        assertEquals(2, BrightnessIconPolicy.ICON_ACTION_DETACH)
        assertEquals(0, BrightnessIconPolicy.ICON_ACTION_NONE)
        assertEquals(BrightnessIconPolicy.ICON_ACTION_ATTACH, BrightnessIconPolicy.iconAction(true, false))
        assertEquals(BrightnessIconPolicy.ICON_ACTION_NONE, BrightnessIconPolicy.iconAction(true, true))
        assertEquals(BrightnessIconPolicy.ICON_ACTION_NONE, BrightnessIconPolicy.iconAction(false, false))
        assertEquals(BrightnessIconPolicy.ICON_ACTION_DETACH, BrightnessIconPolicy.iconAction(false, true))
        for (enabled in listOf(true, false)) {
            for (bound in listOf(true, false)) {
                assertEquals(
                    BrightnessIconPolicy.shouldAttachClickListener(enabled, bound),
                    BrightnessIconPolicy.iconAction(enabled, bound) == BrightnessIconPolicy.ICON_ACTION_ATTACH,
                )
            }
        }
    }

    @Test
    fun brightnessPolicy_clickListenerBinderRestoresOriginalClickable() {
        // 模拟 AOSP View.setOnClickListener 行为：设置监听后强制 clickable=true，传 null 也不会改回 false。
        class FakeView(initialClickable: Boolean) {
            var clickable: Boolean = initialClickable
            var listener: (() -> Unit)? = null
        }
        fun fakeBinder() = BrightnessIconPolicy.ClickListenerBinder<FakeView>(
            setListener = { view, action ->
                view.clickable = true
                view.listener = action
            },
            getClickable = { it.clickable },
            setClickable = { view, value -> view.clickable = value },
        )

        val binder = fakeBinder()
        val iconA = FakeView(initialClickable = false)
        val iconB = FakeView(initialClickable = true)
        var clicks = 0

        binder.bind(iconA) { clicks++ }
        assertTrue(iconA.clickable)
        assertTrue(binder.isBound(iconA))
        iconA.listener?.invoke()
        assertEquals(1, clicks)

        // 重复 bind 不得把已记录的原始 clickable=false 覆盖成 true。
        binder.bind(iconA) { clicks += 10 }
        binder.unbind(iconA)
        assertNull(iconA.listener)
        assertFalse("unbind must restore original clickable=false", iconA.clickable)
        assertFalse(binder.isBound(iconA))

        // 幂等解绑不改动后续状态。
        binder.unbind(iconA)
        assertFalse(iconA.clickable)

        binder.bind(iconB) { clicks++ }
        binder.unbindAll()
        assertTrue("iconB original clickable=true must be restored", iconB.clickable)
        assertNull(iconB.listener)
        assertFalse(binder.isBound(iconB))
        assertEquals(1, clicks)
    }

    @Test
    fun brightnessPolicy_pendingDetachRechecksSwitchBeforeCleanup() {
        class FakeView(var clickable: Boolean) {
            var listener: (() -> Unit)? = null
        }
        val binder = BrightnessIconPolicy.ClickListenerBinder<FakeView>(
            setListener = { view, action ->
                view.clickable = true
                view.listener = action
            },
            getClickable = { it.clickable },
            setClickable = { view, value -> view.clickable = value },
        )

        var enabled = true
        var handled = 0
        val view = FakeView(false)
        binder.bind(view) { if (enabled) handled++ }

        val mainQueue = ArrayDeque<Runnable>()
        fun onPrefChanged() {
            if (!enabled) {
                mainQueue.add(Runnable {
                    if (BrightnessIconPolicy.shouldRunPendingDetach(enabled)) {
                        binder.unbindAll()
                    }
                })
            }
        }

        // 快速关闭再开启：队列里的异步清理在开启后才执行，必须跳过。
        enabled = false
        onPrefChanged()
        enabled = true
        while (mainQueue.isNotEmpty()) mainQueue.removeFirst().run()

        assertTrue(binder.isBound(view))
        assertNotNull(view.listener)
        assertTrue(view.clickable)
        view.listener?.invoke()
        assertEquals(1, handled)

        // 关闭后保持关闭：异步清理正常执行并恢复原始 clickable=false。
        enabled = false
        onPrefChanged()
        onPrefChanged()
        while (mainQueue.isNotEmpty()) mainQueue.removeFirst().run()

        assertFalse(binder.isBound(view))
        assertNull(view.listener)
        assertFalse(view.clickable)
        assertTrue(BrightnessIconPolicy.shouldRunPendingDetach(false))
        assertFalse(BrightnessIconPolicy.shouldRunPendingDetach(true))
    }

    @Test
    fun editButtonPolicy_visibilityRestoreDecisionMatrix() {
        assertEquals(EditButtonPolicy.VISIBILITY_HIDE, EditButtonPolicy.buttonVisibilityAction(true, false))
        assertEquals(EditButtonPolicy.VISIBILITY_NONE, EditButtonPolicy.buttonVisibilityAction(true, true))
        assertEquals(EditButtonPolicy.VISIBILITY_NONE, EditButtonPolicy.buttonVisibilityAction(false, false))
        assertEquals(EditButtonPolicy.VISIBILITY_RESTORE, EditButtonPolicy.buttonVisibilityAction(false, true))
        assertTrue(EditButtonPolicy.resolveAvailable(false, true))
        assertFalse(EditButtonPolicy.resolveAvailable(true, true))
    }

    @Test
    fun carSicknessTilePolicy_componentsSignatureAndOverride() {
        assertTrue(CarSicknessTilePolicy.isSupportedPluginComponent("miui.systemui.quicksettings.LocalMiuiQSTilePlugin"))
        assertTrue(CarSicknessTilePolicy.isSupportedPluginComponent("miui.systemui.controlcenter.MiuiControlCenter"))
        assertFalse(CarSicknessTilePolicy.isSupportedPluginComponent("miui.systemui.notification.NotificationStatPluginImpl"))

        val method = TileSupportStub::class.java.getDeclaredMethod("isSupportCarSickness", String::class.java)
        assertTrue(
            CarSicknessTilePolicy.isMethodSignature(
                method,
                "isSupportCarSickness",
                listOf("java.lang.String"),
                "boolean",
            )
        )
        assertFalse(
            CarSicknessTilePolicy.isMethodSignature(
                method,
                "isSupportCarSickness",
                listOf("java.lang.String"),
                "int",
            )
        )
        val wrongMethod = TileSupportStub::class.java.getDeclaredMethod("isSupportCarSicknessInt", String::class.java)
        assertFalse(
            CarSicknessTilePolicy.isMethodSignature(
                wrongMethod,
                "isSupportCarSickness",
                listOf("java.lang.String"),
                "int",
            )
        )
        assertNull(CarSicknessTilePolicy.overrideSupportResult(false))
        assertEquals(true, CarSicknessTilePolicy.overrideSupportResult(true))
    }
}

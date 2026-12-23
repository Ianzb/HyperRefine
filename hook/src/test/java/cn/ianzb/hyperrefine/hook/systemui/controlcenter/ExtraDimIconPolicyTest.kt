package cn.ianzb.hyperrefine.hook.systemui.controlcenter

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.lang.reflect.Constructor

class ExtraDimIconPolicyTest {

    private open class FakeIcon

    private class SubIcon : FakeIcon()

    private class UnrelatedIcon

    private class StateHolder {
        @JvmField
        var icon: FakeIcon? = null

        @JvmField
        val fixedIcon: FakeIcon = FakeIcon()

        companion object {
            @JvmField
            var staticIcon: FakeIcon = FakeIcon()

            @JvmStatic
            fun staticRefresh() {
            }
        }

        fun handleUpdateState(state: StateHolder?, obj: Any?) {
            check(state != null || obj == null)
        }

        fun refreshState() {
        }
    }

    private class FakeDrawable

    private open class BaseDrawableIcon(drawable: FakeDrawable) : FakeIcon() {
        @JvmField
        var ref: Any? = drawable
    }

    private class ConcreteDrawableIcon(drawable: FakeDrawable) : BaseDrawableIcon(drawable)

    private abstract class AbstractDrawableIcon(drawable: FakeDrawable) : FakeIcon() {
        @JvmField
        var ref: Any? = drawable
    }

    private class WrongParamIcon(value: String) : FakeIcon() {
        @JvmField
        var ref: Any? = value
    }

    @Test
    fun constantsMatchRomAndModuleContracts() {
        assertEquals("com.android.systemui.qs.tiles.ReduceBrightColorsTile", ExtraDimIconPolicy.TILE_CLASS)
        assertEquals("com.android.systemui.plugins.qs.QSTile\$State", ExtraDimIconPolicy.QSTILE_STATE_CLASS)
        assertEquals("com.android.systemui.animation.Expandable", ExtraDimIconPolicy.EXPANDABLE_CLASS)
        assertEquals("com.android.systemui.qs.tileimpl.QSTileImpl\$DrawableIcon", ExtraDimIconPolicy.DRAWABLE_ICON_CLASS)
        assertEquals("com.android.systemui.plugins.qs.QSTile\$Icon", ExtraDimIconPolicy.ICON_TYPE_NAME)
        assertEquals("android.content.Context", ExtraDimIconPolicy.CONTEXT_TYPE_NAME)
        assertEquals("android.graphics.drawable.Drawable", ExtraDimIconPolicy.DRAWABLE_TYPE_NAME)
        assertEquals("cn.ianzb.hyperrefine", ExtraDimIconPolicy.MODULE_PACKAGE)
        assertEquals("ic_reduce_bright_colors", ExtraDimIconPolicy.DRAWABLE_NAME)
        assertEquals(50L, ExtraDimIconPolicy.CLICK_REFRESH_DELAY_MS)
        assertEquals("cc_extra_dim_icon_fix", ControlCenterExtraKeys.EXTRA_DIM_ICON_FIX)
    }

    @Test
    fun instanceMethodValidationEnforcesNameParamsReturnAndNonStatic() {
        val update = StateHolder::class.java.getDeclaredMethod("handleUpdateState", StateHolder::class.java, Any::class.java)
        assertTrue(
            ExtraDimIconPolicy.isInstanceMethod(
                update,
                "handleUpdateState",
                listOf(StateHolder::class.java.name, "java.lang.Object"),
                "void",
            ),
        )
        assertFalse(ExtraDimIconPolicy.isInstanceMethod(update, "handleUpdateState", emptyList(), "void"))
        assertFalse(
            ExtraDimIconPolicy.isInstanceMethod(
                update,
                "handleUpdateState",
                listOf(StateHolder::class.java.name, "java.lang.Object"),
                "boolean",
            ),
        )
        assertFalse(ExtraDimIconPolicy.isInstanceMethod(null, "handleUpdateState", emptyList(), "void"))

        val staticRefresh = StateHolder::class.java.getDeclaredMethod("staticRefresh")
        assertFalse(ExtraDimIconPolicy.isInstanceMethod(staticRefresh, "staticRefresh", emptyList(), "void"))
        val instanceRefresh = StateHolder::class.java.getDeclaredMethod("refreshState")
        assertTrue(ExtraDimIconPolicy.isInstanceMethod(instanceRefresh, "refreshState", emptyList(), "void"))
    }

    @Test
    fun fieldValidationRejectsFinalStaticAndWrongType() {
        val icon = StateHolder::class.java.getDeclaredField("icon")
        val fixed = StateHolder::class.java.getDeclaredField("fixedIcon")
        val staticField = StateHolder::class.java.getDeclaredField("staticIcon")
        assertTrue(ExtraDimIconPolicy.isWritableIconField(icon, FakeIcon::class.java.name))
        assertFalse(ExtraDimIconPolicy.isWritableIconField(fixed, FakeIcon::class.java.name))
        assertFalse(ExtraDimIconPolicy.isWritableIconField(staticField, FakeIcon::class.java.name))
        assertFalse(ExtraDimIconPolicy.isWritableIconField(icon, SubIcon::class.java.name))
        assertFalse(ExtraDimIconPolicy.isWritableIconField(null, FakeIcon::class.java.name))

        assertTrue(ExtraDimIconPolicy.isReadableInstanceField(icon, "icon", FakeIcon::class.java.name))
        assertTrue(ExtraDimIconPolicy.isReadableInstanceField(fixed, "fixedIcon", FakeIcon::class.java.name))
        assertFalse(ExtraDimIconPolicy.isReadableInstanceField(staticField, "staticIcon", FakeIcon::class.java.name))
    }

    @Test
    fun drawableIconConstructorValidationAndIconCompatibility() {
        val fakeDrawableName = FakeDrawable::class.java.name
        val ctor: Constructor<*> = ConcreteDrawableIcon::class.java.getConstructor(FakeDrawable::class.java)
        assertTrue(ExtraDimIconPolicy.isDrawableIconConstructor(ctor, fakeDrawableName, FakeIcon::class.java))
        assertFalse(ExtraDimIconPolicy.isDrawableIconConstructor(ctor, ExtraDimIconPolicy.DRAWABLE_TYPE_NAME, FakeIcon::class.java))
        assertFalse(ExtraDimIconPolicy.isDrawableIconConstructor(ctor, fakeDrawableName, SubIcon::class.java))
        assertFalse(ExtraDimIconPolicy.isDrawableIconConstructor(ctor, fakeDrawableName, UnrelatedIcon::class.java))

        val abstractCtor = AbstractDrawableIcon::class.java.getDeclaredConstructor(FakeDrawable::class.java)
        assertFalse(ExtraDimIconPolicy.isDrawableIconConstructor(abstractCtor, fakeDrawableName, FakeIcon::class.java))

        val wrongParam = WrongParamIcon::class.java.getConstructor(String::class.java)
        assertFalse(ExtraDimIconPolicy.isDrawableIconConstructor(wrongParam, fakeDrawableName, FakeIcon::class.java))

        assertTrue(ExtraDimIconPolicy.isUsableIcon(FakeIcon::class.java, SubIcon()))
        assertFalse(ExtraDimIconPolicy.isUsableIcon(FakeIcon::class.java, UnrelatedIcon()))
        assertFalse(ExtraDimIconPolicy.isUsableIcon(FakeIcon::class.java, null))
    }
}

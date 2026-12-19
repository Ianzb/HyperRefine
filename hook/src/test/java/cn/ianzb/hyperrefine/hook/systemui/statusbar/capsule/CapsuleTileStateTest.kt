package cn.ianzb.hyperrefine.hook.systemui.statusbar.capsule

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CapsuleTileStateTest {

    private class TileWithStateObject(private val state: Any?) {
        fun getState(): Any? = state
    }

    private class StateWithGetter(private val code: Int) {
        fun getState(): Int = code
    }

    private class StateWithField {
        @JvmField
        var state: Int = 2
    }

    private class StateWithStaleZeroGetter(private val code: Int) {
        @JvmField
        var state: Int = code

        fun getState(): Int = 0
    }

    private class ThrowingTile {
        fun getState(): Any = throw IllegalStateException("unavailable")
    }

    private class ListeningTile(private val listening: Boolean, private val destroyed: Boolean = false) {
        fun isListening(): Boolean = listening

        fun isDestroyed(): Boolean = destroyed
    }

    private class ListeningOnlyTile {
        fun isListening(): Boolean = true
    }

    private class BrokenDestroyedTile {
        fun isListening(): Boolean = true

        fun isDestroyed(): Boolean = throw IllegalStateException("broken")
    }

    private class WrongTypeListeningTile {
        fun isListening(): String = "yes"
    }

    private class ArgListeningTile {
        @Suppress("unused")
        fun isListening(flag: Boolean): Boolean = flag
    }

    @Test
    fun readsActiveAndInactiveFromStateGetterOrField() {
        assertEquals(true, CapsuleTileState.readActive(TileWithStateObject(StateWithGetter(2))))
        assertEquals(false, CapsuleTileState.readActive(TileWithStateObject(StateWithGetter(1))))
        assertEquals(true, CapsuleTileState.readActive(TileWithStateObject(StateWithField())))
        assertEquals(true, CapsuleTileState.readActive(TileWithStateObject(StateWithStaleZeroGetter(2))))
        assertEquals(true, CapsuleTileState.readActive(TileWithStateObject(2)))
    }

    @Test
    fun treatsUnavailableUnknownAndBrokenStateAsUnreadable() {
        assertNull(CapsuleTileState.readActive(null))
        assertNull(CapsuleTileState.readActive(TileWithStateObject(StateWithGetter(0))))
        assertNull(CapsuleTileState.readActive(TileWithStateObject(StateWithGetter(9))))
        assertNull(CapsuleTileState.readActive(TileWithStateObject(null)))
        assertNull(CapsuleTileState.readActive(TileWithStateObject(Any())))
        assertNull(CapsuleTileState.readActive(ThrowingTile()))
    }

    @Test
    fun officialClickRequiresListeningAndNotDestroyedTile() {
        assertEquals(true, CapsuleTileState.isListening(ListeningTile(listening = true)))
        assertEquals(false, CapsuleTileState.isListening(ListeningTile(listening = false)))
        assertEquals(false, CapsuleTileState.isListening(ListeningTile(listening = true, destroyed = true)))
        assertEquals(true, CapsuleTileState.isListening(ListeningOnlyTile()))
    }

    @Test
    fun treatsMissingBrokenOrMismatchedLivenessAsNotListening() {
        assertEquals(false, CapsuleTileState.isListening(null))
        assertEquals(false, CapsuleTileState.isListening(Any()))
        assertEquals(false, CapsuleTileState.isListening(BrokenDestroyedTile()))
        assertEquals(false, CapsuleTileState.isListening(WrongTypeListeningTile()))
        assertEquals(false, CapsuleTileState.isListening(ArgListeningTile()))
    }
}

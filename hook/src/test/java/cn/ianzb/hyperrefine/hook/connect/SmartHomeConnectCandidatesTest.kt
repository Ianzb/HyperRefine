package cn.ianzb.hyperrefine.hook.connect

import org.junit.Assert.assertEquals
import org.junit.Test

class SmartHomeConnectCandidatesTest {

    @Test
    fun prefersCurrentSmartHomeGlassRendererAndMaterialApis() {
        assertEquals(listOf("_m_j.vj9", "_m_j.xj9"), SMART_HOME_GLASS_RENDERERS.toList())
        assertEquals(listOf("_m_j.xk9", "_m_j.zk9"), SMART_HOME_MATERIAL_CLASSES.toList())
    }

    @Test
    fun prefersCurrentSmartHomeOpeningAnimationHelper() {
        assertEquals(listOf("_m_j.l76", "_m_j.n76", "_m_j.sia"), SMART_HOME_ANIMATION_HELPERS.toList())
        assertEquals(
            SMART_HOME_ANIMATION_HELPERS.size,
            SMART_HOME_ANIMATION_HELPERS.toSet().size,
        )
    }
}

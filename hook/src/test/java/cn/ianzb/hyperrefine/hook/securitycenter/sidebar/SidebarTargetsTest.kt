package cn.ianzb.hyperrefine.hook.securitycenter.sidebar

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class SidebarTargetsTest {

    @Test
    fun sharedAdapterEntriesRequireDistinctProbeClasses() {
        val shared = SidebarTargets.entries
            .groupBy { it.adapter to it.allAppsPanel }
            .filterValues { it.size > 1 }
        assertEquals(1, shared.size)
        val entries = shared.values.single()
        entries.forEach { assertNotNull(it.probeClass) }
        assertEquals(setOf("qq.j", "rq.g"), entries.mapNotNull { it.probeClass }.toSet())
    }
}

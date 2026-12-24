package cn.ianzb.hyperrefine.xposed

import org.junit.Assert.*
import org.junit.Test

class ProcessReportsTest {
    private val keys = setOf("a", "b")
    private val initial = HookStatusSnapshot().report("pkg", "pkg", keys, emptySet(), keys)

    @Test fun separateReportsSurviveFailureAndRoundTrip() {
        val second = initial.report("pkg", "pkg:other", keys, setOf("b"), keys)
        val third = second.report("pkg", "pkg", emptySet(), keys, keys)
        assertEquals(setOf("a"), third.applied)
        assertEquals(third.byProcess, decodeReports(third.encodeReports() + "broken"))
        assertTrue(third.report("pkg", "pkg:other", keys, keys, keys).applied.isEmpty())
    }

    @Test fun invalidationRemovesEveryOwnersEvidence() {
        val changed = initial.report("other", "other", keys, emptySet(), keys).invalidateKeys(setOf("a"))
        assertEquals(setOf("b"), changed.applied)
        assertEquals(setOf("a"), changed.pending)
        assertTrue(changed.byProcess.values.none { "a" in it })
    }

    @Test fun probeDistinguishesErrorsFromNoProcess() {
        fun probe(code: Int, text: String) = ProcessProbe.from(RootHelper.ExecutionResult.Completed(code, text, false))
        assertEquals(ProcessProbe.UNKNOWN, ProcessProbe.from(RootHelper.ExecutionResult.TimedOut))
        assertEquals(ProcessProbe.UNKNOWN, ProcessProbe.from(RootHelper.ExecutionResult.StartFailed("failed")))
        assertEquals(ProcessProbe.UNKNOWN, probe(1, "denied"))
        assertEquals(ProcessProbe.UNKNOWN, probe(0, ""))
        assertEquals(ProcessProbe.ABSENT, probe(1, ""))
        assertEquals(ProcessProbe.RUNNING, probe(0, "42 43"))
    }
}

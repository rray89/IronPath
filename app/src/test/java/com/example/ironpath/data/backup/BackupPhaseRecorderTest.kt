package com.example.ironpath.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupPhaseRecorderTest {
    @Test
    fun measureReturnsTheResultAndRecordsThePhaseOnceAlsoOnFailure() {
        val recorded = mutableListOf<Pair<BackupPhase, Long>>()
        val recorder = BackupPhaseRecorder { phase, nanos -> recorded += phase to nanos }

        assertEquals("done", recorder.measure(BackupPhase.Verify) { "done" })
        assertThrows(IllegalStateException::class.java) {
            recorder.measure(BackupPhase.Network) { error("offline") }
        }

        assertEquals(listOf(BackupPhase.Verify, BackupPhase.Network), recorded.map { it.first })
        assertTrue(recorded.all { it.second >= 0 })
    }
}

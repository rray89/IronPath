package com.example.ironpath.dev

import com.example.ironpath.data.backup.BackupSnapshotCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class SyntheticTrainingHistoryTest {
    @Test
    fun aLargerHistoryKeepsEveryRowOfASmallerOne() {
        val small = SyntheticTrainingHistory.bundle(70)
        val large = SyntheticTrainingHistory.bundle(210)

        assertEquals(small, SyntheticTrainingHistory.bundle(70))
        assertEquals(small.weeklyPlans, large.weeklyPlans.take(small.weeklyPlans.size))
        assertEquals(small.plannedWorkouts, large.plannedWorkouts.take(70))
        assertEquals(small.workoutLogs, large.workoutLogs.take(70))
        assertEquals(small.loggedSets, large.loggedSets.take(small.loggedSets.size))
        assertTrue(large.allStableIds().containsAll(small.allStableIds()))
    }

    @Test
    fun rejectsCountsOutsideTheSupportedRange() {
        listOf(0, -1, SyntheticTrainingHistory.MAX_WORKOUTS + 1).forEach { count ->
            assertThrows(IllegalArgumentException::class.java) {
                SyntheticTrainingHistory.bundle(count)
            }
        }
    }

    /**
     * Encoding once rebuilt the whole chunk for every row, which took over a minute here. The limit
     * is far above the time a single pass needs, so a slow machine does not fail it.
     */
    @Test(timeout = 20_000)
    fun theLargestHistoryFitsOneBackupAndEncodesInOnePass() {
        val history = SyntheticTrainingHistory.bundle(SyntheticTrainingHistory.MAX_WORKOUTS)
        val codec = BackupSnapshotCodec()

        val snapshot = codec.encode(history)

        assertEquals(BackupSnapshotCodec.MAX_CHUNKS, snapshot.chunks.size)
        val decoded = codec.decode(snapshot)
        assertEquals(history.allStableIds(), decoded.allStableIds())
        assertEquals(snapshot.contentDigest, codec.encode(decoded).contentDigest)
    }
}

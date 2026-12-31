package com.example.ironpath.dev

import androidx.room.withTransaction
import com.example.ironpath.data.backup.RoomBackupStore
import com.example.ironpath.data.local.IronPathDatabase
import com.example.ironpath.data.local.requireWritesAllowed
import javax.inject.Inject

/** Grows a test profile to a given number of made-up workouts. Never mixes with real data. */
class SyntheticHistorySeeder
@Inject
constructor(
    private val database: IronPathDatabase,
    private val backupStore: RoomBackupStore,
) {
    /** Returns the number of workouts added; zero when the profile already holds that many. */
    suspend fun growTo(workoutCount: Int): Int {
        val target = SyntheticTrainingHistory.bundle(workoutCount)
        val syntheticIds =
            SyntheticTrainingHistory.bundle(SyntheticTrainingHistory.MAX_WORKOUTS).allStableIds()
        return database.withTransaction {
            database.requireWritesAllowed()
            val existing = backupStore.export().allStableIds()
            check(syntheticIds.containsAll(existing)) { "This profile holds other training data" }
            check(database.sessionDao().getActiveSession() == null) { "A workout is in progress" }

            val newLogs = target.workoutLogs.filter { it.id !in existing }
            if (newLogs.isEmpty()) return@withTransaction 0
            val dao = database.backupDao()
            dao.insertWeeklyPlans(target.weeklyPlans.filter { it.id !in existing })
            dao.insertPlannedWorkouts(target.plannedWorkouts.filter { it.id !in existing })
            dao.insertPlannedExercises(target.plannedExercises.filter { it.id !in existing })
            dao.insertWorkoutLogs(newLogs)
            dao.insertLoggedExercises(target.loggedExercises.filter { it.id !in existing })
            dao.insertLoggedSets(target.loggedSets.filter { it.id !in existing })
            dao.insertPersonalRecords(target.personalRecords.filter { it.id !in existing })
            backupStore.markIncludedDataChanged()
            newLogs.size
        }
    }
}

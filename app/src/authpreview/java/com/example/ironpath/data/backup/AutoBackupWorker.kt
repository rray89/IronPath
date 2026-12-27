package com.example.ironpath.data.backup

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkInfo
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.await
import com.example.ironpath.domain.account.AccountId
import com.example.ironpath.domain.account.AccountSessionAdapter
import com.example.ironpath.domain.backup.AutoBackupResult
import com.example.ironpath.domain.backup.AutomaticBackup
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

/** Decides one attempt. It rereads the opt-in, because work can run long after it was queued. */
class AutoBackupRunner
@Inject
constructor(
    private val consent: AutoBackupConsentStore,
    private val sessions: AccountSessionAdapter,
    private val backup: AutomaticBackup,
) {
    suspend fun run(previousAttempts: Int): AutoBackupResult {
        val owner = consent.ownerUid.first() ?: return AutoBackupResult.Done
        if (sessions.readSession()?.id?.opaqueValue != owner) return AutoBackupResult.Done
        val result = backup.backUpAutomatically(AccountId(owner))
        return if (result == AutoBackupResult.Retry && previousAttempts >= MAX_RETRIES)
            AutoBackupResult.NeedsReview
        else result
    }

    internal companion object {
        /**
         * Waits double from 30 seconds up to WorkManager's five-hour limit, so this covers more
         * than the 24 hours an interrupted upload can hold the only upload slot.
         */
        const val MAX_RETRIES = 20
    }
}

class AutoBackupWorker(context: Context, parameters: WorkerParameters) :
    CoroutineWorker(context, parameters) {
    @EntryPoint
    @InstallIn(SingletonComponent::class)
    interface Dependencies {
        fun autoBackupRunner(): AutoBackupRunner
    }

    override suspend fun doWork(): Result {
        val runner =
            EntryPointAccessors.fromApplication(applicationContext, Dependencies::class.java)
                .autoBackupRunner()
        return when (runner.run(runAttemptCount)) {
            AutoBackupResult.Done -> Result.success()
            AutoBackupResult.Retry -> Result.retry()
            AutoBackupResult.NeedsReview -> Result.failure()
        }
    }
}

@Singleton
class WorkManagerAutoBackupQueue
@Inject
constructor(@param:ApplicationContext private val context: Context) : AutoBackupQueue {
    private val work: WorkManager
        get() = WorkManager.getInstance(context)

    override val stopped: Flow<Boolean>
        get() = work.getWorkInfosForUniqueWorkFlow(NAME).map { hasStopped(it.states()) }

    override suspend fun enqueue() {
        if (!needsNewWork(work.getWorkInfosForUniqueWorkFlow(NAME).first().states())) return
        val request =
            OneTimeWorkRequestBuilder<AutoBackupWorker>()
                .setConstraints(
                    Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()
                )
                // Changes made together, such as a workout and its records, become one upload.
                .setInitialDelay(15, TimeUnit.SECONDS)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
        // Never REPLACE: cancelling a running upload would leave the only upload slot occupied.
        work.enqueueUniqueWork(NAME, ExistingWorkPolicy.APPEND_OR_REPLACE, request).await()
    }

    private fun List<WorkInfo>.states() = map { it.state }

    private companion object {
        const val NAME = "auto-backup"
    }
}

/**
 * Work that has not started reads Room when it runs, so it already covers this change. Running work
 * may have read Room before the change, so it needs a follow-up.
 */
internal fun needsNewWork(states: List<WorkInfo.State>): Boolean =
    states.none { it == WorkInfo.State.ENQUEUED || it == WorkInfo.State.BLOCKED }

internal fun hasStopped(states: List<WorkInfo.State>): Boolean =
    states.any { it == WorkInfo.State.FAILED } && states.all { it.isFinished }

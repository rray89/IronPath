package com.example.ironpath.dev

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.ironpath.data.account.AccountSessionOperationGate
import com.example.ironpath.data.backup.*
import com.example.ironpath.domain.account.AccountId
import com.example.ironpath.domain.account.AccountProfile
import com.example.ironpath.domain.backup.*
import com.example.ironpath.testutil.FakeAccountSessionAdapter
import com.example.ironpath.testutil.FileBackedRoomTestDatabaseRule
import com.example.ironpath.testutil.SequenceIdProvider
import com.example.ironpath.testutil.TestData
import java.util.Collections
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SyntheticHistoryRestoreTest {
    @get:Rule val databases = FileBackedRoomTestDatabaseRule()

    @Test
    fun seederGrowsAProfileWithoutRepeatingRows() = runBlocking {
        val database = databases.open()
        val local = RoomBackupStore(database, SequenceIdProvider("installation"))
        val seeder = SyntheticHistorySeeder(database, local)

        assertEquals(3, seeder.growTo(3))
        assertEquals(4, seeder.growTo(7))
        val revision = local.capture().metadata.localChangeRevision
        assertEquals(0, seeder.growTo(7))

        val captured = local.capture()
        assertEquals(revision, captured.metadata.localChangeRevision)
        assertEquals(
            SyntheticTrainingHistory.bundle(7).allStableIds(),
            captured.bundle.allStableIds()
        )
        assertEquals(7, captured.bundle.workoutLogs.size)
    }

    @Test
    fun seederLeavesAProfileWithOtherTrainingDataUntouched() = runBlocking {
        val database = databases.open()
        val local = RoomBackupStore(database, SequenceIdProvider("installation"))
        database.recordDao().insertRecord(TestData.record(id = "own-record"))
        local.markIncludedDataChanged()
        val before = local.capture()

        val result = runCatching { SyntheticHistorySeeder(database, local).growTo(3) }

        assertTrue(result.exceptionOrNull() is IllegalStateException)
        assertEquals(before, local.capture())
    }

    @Test
    fun longHistoryRestoresIntoAnEmptyProfileAndReportsEachPhase() = runBlocking {
        val database = databases.open()
        val local = RoomBackupStore(database, SequenceIdProvider("installation"))
        val account = AccountId("large-history-owner")
        SyntheticHistorySeeder(database, local).growTo(workoutsForThisDevice())
        val history = local.capture().bundle
        val phases = Collections.synchronizedList(mutableListOf<Pair<BackupPhase, Long>>())
        val recorder = BackupPhaseRecorder { phase, nanos ->
            phases += phase to nanos
            Log.i("BackupTiming", "$phase ${nanos / 1_000_000} ms")
        }
        val snapshot =
            recorder.measure(BackupPhase.PrepareBackup) { BackupSnapshotCodec().encode(history) }
        assertTrue(snapshot.chunks.size > 1)
        assertTrue(local.resetLocalProfile() is LocalProfileResetResult.Committed)
        phases.clear()
        val coordinator = coordinator(local, CompleteRemote(snapshot), account, recorder)

        val preview = (coordinator.previewRestore() as RestorePreviewResult.Ready).preview
        assertEquals(BackupActionResult.Completed, coordinator.confirmRestore(preview.id))
        coordinator.refreshStatus()

        assertEquals(
            listOf(
                BackupPhase.Verify,
                BackupPhase.WriteLocal,
                BackupPhase.FinishRestore,
                BackupPhase.RefreshStatus,
            ),
            phases.map { it.first }
        )
        val restored = local.capture()
        assertEquals(
            history.copy(localChangeRevision = restored.metadata.localChangeRevision),
            restored.bundle
        )
        assertTrue(coordinator.status.value is BackupStatus.UpToDate)
    }

    /**
     * The API 29 emulator allows an app 16 MB on the CI machine and 48 MB on an Apple silicon Mac.
     * With so little memory the test restores a history of two chunks, otherwise the largest one.
     */
    private fun workoutsForThisDevice(): Int {
        val memoryMb = Runtime.getRuntime().maxMemory() / (1024 * 1024)
        return if (memoryMb >= 48) SyntheticTrainingHistory.MAX_WORKOUTS else 100
    }

    private fun coordinator(
        local: RoomBackupStore,
        remote: RemoteBackupStore,
        account: AccountId,
        recorder: BackupPhaseRecorder,
    ) =
        CloudManualBackupCoordinator(
            local,
            remote,
            FakeAccountSessionAdapter(remote).apply {
                session = AccountProfile(account, "Large history", "")
            },
            object : InstallationGuard {
                override suspend fun validate() = InstallationValidationResult.Validated
            },
            SequenceIdProvider("preview"),
            AccountSessionOperationGate(),
            Dispatchers.Default,
            recorder,
        )

    private class CompleteRemote(snapshot: EncodedBackupSnapshot) : RemoteBackupStore {
        private val artifact =
            RemoteBackupArtifact(
                RemoteBackupSummary(
                    "large-backup",
                    TestData.BASE_TIME,
                    "other-installation",
                    snapshot.entityCounts
                ),
                1,
                snapshot
            )

        override suspend fun latest(accountId: AccountId) = RemoteBackupRead.Complete(artifact)

        override suspend fun publish(
            accountId: AccountId,
            expectedGeneration: Long,
            sourceInstallationId: String,
            snapshot: EncodedBackupSnapshot
        ): RemoteBackupPublish = error("Restore must never publish")

        override suspend fun retryRetention(
            accountId: AccountId,
            expectedGeneration: Long,
            latestBackupId: String
        ): RemoteBackupRetention = error("Restore must never clean up cloud data")
    }
}

package com.example.ironpath.data.backup

import androidx.work.WorkInfo.State
import com.example.ironpath.data.account.AccountSessionOperationGate
import com.example.ironpath.data.local.entity.AccountBackupMetadata
import com.example.ironpath.domain.account.AccountId
import com.example.ironpath.domain.account.AccountProfile
import com.example.ironpath.domain.account.AccountSessionAdapter
import com.example.ironpath.domain.backup.AutoBackupResult
import com.example.ironpath.domain.backup.AutomaticBackup
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import java.io.File
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

@OptIn(ExperimentalCoroutinesApi::class)
class CloudAutoBackupControllerTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun `off by default and unavailable before the first confirmed backup`() = test { f ->
        f.metadata.value = f.metadata.value!!.copy(lastObservedRemoteGeneration = 0)
        assertFalse(f.subject.state.first().canEnable)
        assertFalse(f.subject.setEnabled(true))
        assertNull(f.consent.ownerUid.value)
        f.change(2)
        assertEquals(0, f.queue.enqueued)
    }

    @Test
    fun `turning on sends an existing change and then each new one`() = test { f ->
        f.change(2)
        assertEquals(0, f.queue.enqueued)
        assertTrue(f.subject.setEnabled(true))
        assertEquals(1, f.queue.enqueued)
        f.change(3)
        assertEquals(2, f.queue.enqueued)
        f.metadata.value = f.metadata.value!!.copy(lastCompleteLocalRevision = 3)
        assertEquals(2, f.queue.enqueued)
        f.subject.setEnabled(false)
        f.change(4)
        assertEquals(2, f.queue.enqueued)
    }

    @Test
    fun `a new process finds a change the old one never queued`() =
        runTest(UnconfinedTestDispatcher()) {
            val f = Fixture(backgroundScope)
            f.consent.ownerUid.value = "owner"
            f.change(2)
            assertEquals(0, f.queue.enqueued)
            f.subject.start()
            assertEquals(1, f.queue.enqueued)
        }

    @Test
    fun `signing out ends the opt-in so signing back in uploads nothing`() = test { f ->
        f.subject.setEnabled(true)
        f.signIn(null)
        assertNull(f.consent.ownerUid.value)
        f.change(2)
        f.signIn("owner")
        assertFalse(f.subject.state.first().enabled)
        assertEquals(0, f.queue.enqueued)
    }

    @Test
    fun `a failed withdrawal applies at once and is written later`() = runTest {
        val f = StoreWithBlockedWrites(backgroundScope)
        f.block()
        assertFalse(f.store.save(null))
        assertNull(f.store.ownerUid.first())
        assertTrue(f.savedText().contains("owner"))
        f.unblock()
        advanceTimeBy(31_000)
        assertFalse(f.savedText().contains("owner"))
    }

    @Test
    fun `a newer opt-in is not erased by an older withdrawal`() = runTest {
        val f = StoreWithBlockedWrites(backgroundScope)
        f.block()
        assertFalse(f.store.save(null))
        f.unblock()
        assertTrue(f.store.save("owner"))
        advanceTimeBy(61_000)
        assertEquals("owner", f.store.ownerUid.first())
        assertTrue(f.savedText().contains("owner"))
    }

    private inner class StoreWithBlockedWrites(scope: CoroutineScope) {
        private val file = File(folder.newFolder(), "consent.preferences_pb")
        val store = DataStoreAutoBackupConsentStore(scope) { file }

        // DataStore writes a sibling temporary file first; a filled directory blocks the write.
        private val blocker = File(file.path + ".tmp")

        suspend fun block() {
            assertTrue(store.save("owner"))
            assertTrue(File(blocker, "child").mkdirs())
        }

        fun unblock() = assertTrue(blocker.deleteRecursively())

        fun savedText() = file.readText(Charsets.ISO_8859_1).substringAfter("opted_in_owner", "")
    }

    @Test
    fun `an opt-in still being saved at sign-out does not outlive it`() {
        for (signBackIn in listOf(false, true)) test { f ->
            val release = CompletableDeferred<Unit>()
            f.consent.beforeOptIn = { release.await() }
            val optIn = async { f.subject.setEnabled(true) }
            f.gate.withSessionMutation { _, _ ->
                AccountSessionOperationGate.MutationResult(f.signIn(null), true)
            }
            if (signBackIn) f.signIn("owner")
            release.complete(Unit)
            assertFalse(optIn.await())
            assertNull(f.consent.ownerUid.value)
            f.signIn("owner")
            f.change(2)
            assertFalse(f.subject.state.first().enabled)
        }
    }

    @Test
    fun `another account never inherits the opt-in`() = test { f ->
        f.subject.setEnabled(true)
        f.signIn("other")
        f.change(2)
        assertFalse(f.subject.state.first().canEnable)
        assertNull(f.consent.ownerUid.value)
        assertEquals(0, f.queue.enqueued)
    }

    @Test
    fun `stopped work asks for review only while a change is unsent`() = test { f ->
        f.subject.setEnabled(true)
        f.change(2)
        f.queue.stopped.value = true
        assertTrue(f.subject.state.first().needsReview)
        f.metadata.value = f.metadata.value!!.copy(lastCompleteLocalRevision = 2)
        assertFalse(f.subject.state.first().needsReview)
    }

    @Test
    fun `queued work does nothing after opt-out or an account change`() = runTest {
        val f = Fixture(backgroundScope)
        var calls = 0
        val runner =
            f.runner {
                calls++
                AutoBackupResult.Done
            }
        assertEquals(AutoBackupResult.Done, runner.run(0))
        f.consent.ownerUid.value = "owner"
        f.signIn("other")
        assertEquals(AutoBackupResult.Done, runner.run(0))
        assertEquals(0, calls)
        f.signIn("owner")
        assertEquals(AutoBackupResult.Done, runner.run(0))
        assertEquals(1, calls)
    }

    @Test
    fun `retries are bounded`() = runTest {
        val f = Fixture(backgroundScope)
        f.consent.ownerUid.value = "owner"
        val runner = f.runner { AutoBackupResult.Retry }
        assertEquals(AutoBackupResult.Retry, runner.run(AutoBackupRunner.MAX_RETRIES - 1))
        assertEquals(AutoBackupResult.NeedsReview, runner.run(AutoBackupRunner.MAX_RETRIES))
    }

    @Test
    fun `only running or finished work needs a follow-up`() {
        assertTrue(needsNewWork(emptyList()))
        assertTrue(needsNewWork(listOf(State.RUNNING)))
        assertTrue(needsNewWork(listOf(State.FAILED)))
        assertFalse(needsNewWork(listOf(State.ENQUEUED)))
        assertFalse(needsNewWork(listOf(State.RUNNING, State.BLOCKED)))
        assertTrue(hasStopped(listOf(State.FAILED, State.FAILED)))
        assertFalse(hasStopped(listOf(State.FAILED, State.ENQUEUED)))
        assertFalse(hasStopped(listOf(State.SUCCEEDED)))
        assertFalse(hasStopped(emptyList()))
    }

    @Test
    fun `stored opt-in survives and a corrupt file means off`() = runTest {
        val file = File(folder.root, "consent.preferences_pb")
        val store = DataStoreAutoBackupConsentStore(backgroundScope) { file }
        assertNull(store.ownerUid.first())
        assertTrue(store.save("owner"))
        assertEquals("owner", store.ownerUid.first())
        assertTrue(store.save(null))
        assertNull(store.ownerUid.first())
        val corrupt = File(folder.root, "corrupt.preferences_pb").apply { writeText("not a store") }
        assertNull(DataStoreAutoBackupConsentStore(backgroundScope) { corrupt }.ownerUid.first())
    }

    private fun test(block: suspend TestScope.(Fixture) -> Unit) =
        runTest(UnconfinedTestDispatcher()) {
            val fixture = Fixture(backgroundScope)
            fixture.subject.start()
            block(fixture)
        }

    private class Fixture(scope: CoroutineScope) {
        val consent = Consent()
        val queue = Queue()
        val gate = AccountSessionOperationGate()
        val metadata =
            MutableStateFlow<AccountBackupMetadata?>(
                AccountBackupMetadata(
                    ownerUid = "owner",
                    installationId = "installation",
                    localChangeRevision = 1,
                    lastCompleteLocalRevision = 1,
                    lastObservedRemoteGeneration = 1,
                )
            )
        // Buffered like the real callbackFlow, so a busy observer never blocks the sign-out itself.
        private val changes = MutableSharedFlow<Unit>(extraBufferCapacity = 64)
        private var uid: String? = "owner"
        private val sessions =
            mockk<AccountSessionAdapter> {
                every { sessionChanges } returns changes
                coEvery { readSession() } answers
                    {
                        uid?.let { AccountProfile(AccountId(it), "Name", "") }
                    }
            }
        val subject = CloudAutoBackupController(consent, { metadata }, sessions, queue, gate, scope)

        fun change(revision: Long) {
            metadata.value = metadata.value!!.copy(localChangeRevision = revision)
        }

        suspend fun signIn(account: String?) {
            uid = account
            changes.emit(Unit)
        }

        fun runner(backup: () -> AutoBackupResult) =
            AutoBackupRunner(
                consent,
                sessions,
                object : AutomaticBackup {
                    override suspend fun backUpAutomatically(expected: AccountId) = backup()
                }
            )
    }

    private class Consent : AutoBackupConsentStore {
        override val ownerUid = MutableStateFlow<String?>(null)

        var beforeOptIn: suspend () -> Unit = {}

        override suspend fun save(ownerUid: String?): Boolean {
            if (ownerUid != null) beforeOptIn()
            this.ownerUid.value = ownerUid
            return true
        }
    }

    private class Queue : AutoBackupQueue {
        override val stopped = MutableStateFlow(false)
        var enqueued = 0

        override suspend fun enqueue() {
            enqueued++
        }
    }
}

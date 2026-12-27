package com.example.ironpath.data.backup

import com.example.ironpath.data.account.AccountSessionOperationGate
import com.example.ironpath.data.local.entity.AccountBackupMetadata
import com.example.ironpath.domain.account.AccountSessionAdapter
import com.example.ironpath.domain.backup.AutoBackupController
import com.example.ironpath.domain.backup.AutoBackupState
import javax.inject.Inject
import javax.inject.Qualifier
import javax.inject.Singleton
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

@Qualifier @Retention(AnnotationRetention.BINARY) annotation class AutoBackupScope

fun interface AutoBackupMetadataSource {
    fun observe(): Flow<AccountBackupMetadata?>
}

/** The account that opted in on this device, or null. Never transferred to another device. */
interface AutoBackupConsentStore {
    val ownerUid: Flow<String?>

    suspend fun save(ownerUid: String?): Boolean
}

interface AutoBackupQueue {
    /** The last attempt stopped for good and nothing is waiting to run. */
    val stopped: Flow<Boolean>

    suspend fun enqueue()
}

/**
 * Room is the outbox. Every saved change raises a revision in the same transaction as the data, so
 * a revision ahead of the last complete backup means "not sent yet" even after the process dies.
 * This class only notices that and asks the queue to run; it holds no list of pending uploads.
 */
@Singleton
class CloudAutoBackupController
@Inject
constructor(
    private val consent: AutoBackupConsentStore,
    private val metadata: AutoBackupMetadataSource,
    private val sessions: AccountSessionAdapter,
    private val queue: AutoBackupQueue,
    private val gate: AccountSessionOperationGate,
    @param:AutoBackupScope private val scope: CoroutineScope,
) : AutoBackupController {
    /** Orders opt-in changes, so a slow opt-in cannot be saved behind a sign-out. */
    private val consentChanges = Mutex()

    private data class Snapshot(
        val signedInUid: String?,
        val consentUid: String?,
        val local: AccountBackupMetadata?,
    ) {
        val canEnable: Boolean
            get() =
                signedInUid != null &&
                    local?.ownerUid == signedInUid &&
                    local.lastObservedRemoteGeneration > 0

        val enabled: Boolean
            get() = canEnable && consentUid == signedInUid

        val unsentRevision: Long?
            get() =
                local?.localChangeRevision?.takeIf {
                    enabled && it != local.lastCompleteLocalRevision
                }
    }

    private val signedInUid =
        sessions.sessionChanges
            .onStart { emit(Unit) }
            .map { sessions.readSession()?.id?.opaqueValue }
            .distinctUntilChanged()

    private val snapshots = combine(signedInUid, consent.ownerUid, metadata.observe(), ::Snapshot)

    override val state: Flow<AutoBackupState> =
        combine(snapshots, queue.stopped) { snapshot, stopped ->
                AutoBackupState(
                    supported = true,
                    canEnable = snapshot.canEnable,
                    enabled = snapshot.enabled,
                    needsReview = stopped && snapshot.unsentRevision != null,
                )
            }
            .distinctUntilChanged()

    override fun start() {
        // Signing in must never upload, so the opt-in ends with the session that gave it.
        scope.launch {
            signedInUid.collect { uid ->
                consentChanges.withLock {
                    val saved = consent.ownerUid.first()
                    if (saved != null && saved != uid) consent.save(null)
                }
            }
        }
        scope.launch {
            snapshots
                .map { it.unsentRevision }
                .distinctUntilChanged()
                .filterNotNull()
                .collect { queue.enqueue() }
        }
    }

    override suspend fun setEnabled(enabled: Boolean): Boolean =
        consentChanges.withLock {
            if (!enabled) return@withLock consent.save(null)
            val epoch = gate.sessionEpoch
            val current = snapshots.first()
            if (!current.canEnable || !consent.save(current.signedInUid)) return@withLock false
            val sameSession =
                gate.sessionEpoch == epoch &&
                    sessions.readSession()?.id?.opaqueValue == current.signedInUid
            if (!sameSession) consent.save(null)
            sameSession
        }
}

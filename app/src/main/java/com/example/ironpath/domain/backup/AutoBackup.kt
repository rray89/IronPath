package com.example.ironpath.domain.backup

import com.example.ironpath.domain.account.AccountId
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf

/** One unattended backup attempt. It never merges, restores or replaces anything on the device. */
interface AutomaticBackup {
    suspend fun backUpAutomatically(expected: AccountId): AutoBackupResult
}

enum class AutoBackupResult {
    /** The cloud holds the current training data, or there was nothing new to send. */
    Done,

    /** A temporary problem; the same work is safe to repeat. */
    Retry,

    /** Only a person can decide what to keep. */
    NeedsReview,
}

/** Owns the person's standing opt-in and starts background work for it. */
interface AutoBackupController {
    val state: Flow<AutoBackupState>

    /** Watches for unsent changes for the life of the process. Call once. */
    fun start()

    /** Returns false when the choice could not be saved or is not available now. */
    suspend fun setEnabled(enabled: Boolean): Boolean
}

data class AutoBackupState(
    val supported: Boolean = false,
    /** A signed-in owner has already confirmed one complete backup. */
    val canEnable: Boolean = false,
    val enabled: Boolean = false,
    /** The last attempt stopped, and changes are still only on this device. */
    val needsReview: Boolean = false,
)

object UnavailableAutoBackupController : AutoBackupController {
    override val state: Flow<AutoBackupState> = flowOf(AutoBackupState())

    override fun start() = Unit

    override suspend fun setEnabled(enabled: Boolean): Boolean = false
}

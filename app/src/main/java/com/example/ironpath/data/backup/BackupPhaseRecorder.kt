package com.example.ironpath.data.backup

/** The parts of a cloud backup or restore that are timed separately. */
enum class BackupPhase {
    /** One HTTP request, from sending it to reading the whole reply. */
    Network,
    /** Decoding a snapshot and checking its digests and relations. */
    Verify,
    /** Preparing the undo record and replacing the training data in Room. */
    WriteLocal,
    /** Everything after the restore is committed, until the result is shown. */
    FinishRestore,
    /** The local status check, which also runs at every start of a signed-in app. */
    RefreshStatus,
    PrepareBackup,
    /** A confirmed backup, including its network requests. */
    PublishBackup,
}

/** Receives durations only. Never pass training data, account details or errors here. */
fun interface BackupPhaseRecorder {
    fun record(phase: BackupPhase, elapsedNanos: Long)

    companion object {
        val None = BackupPhaseRecorder { _, _ -> }
    }
}

/** Records the time [block] took, also when it fails. */
internal inline fun <T> BackupPhaseRecorder.measure(phase: BackupPhase, block: () -> T): T {
    val startedAt = System.nanoTime()
    try {
        return block()
    } finally {
        record(phase, System.nanoTime() - startedAt)
    }
}

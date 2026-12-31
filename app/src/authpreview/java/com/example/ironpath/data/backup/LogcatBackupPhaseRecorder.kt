package com.example.ironpath.data.backup

import android.util.Log
import java.util.concurrent.TimeUnit
import javax.inject.Inject

/** Writes phase names and durations to logcat in the private preview build, and nothing else. */
class LogcatBackupPhaseRecorder @Inject constructor() : BackupPhaseRecorder {
    override fun record(phase: BackupPhase, elapsedNanos: Long) {
        Log.i("BackupTiming", "$phase ${TimeUnit.NANOSECONDS.toMillis(elapsedNanos)} ms")
    }
}

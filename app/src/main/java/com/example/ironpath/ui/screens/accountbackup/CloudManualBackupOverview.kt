package com.example.ironpath.ui.screens.accountbackup

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.example.ironpath.domain.backup.AutoBackupState
import com.example.ironpath.domain.backup.BackupFailureReason
import com.example.ironpath.domain.backup.BackupStatus

/** Shared credential-free presentation seam; release has no live cloud route or transport. */
@Composable
internal fun CloudManualBackupOverview(
    manual: ManualBackupUiState,
    backupAvailable: Boolean,
    onBackup: () -> Unit,
    onRefresh: () -> Unit,
    onSync: () -> Unit,
    onRestore: () -> Unit = {},
    onUndo: () -> Unit = {},
    onAutoBackupChange: (Boolean) -> Unit = {},
) {
    val failure = manual.cloudFailureReason()
    Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
        AccountSection(
            backupStatusLabel(manual.status),
            if (manual.status == BackupStatus.ReviewRequired)
                "Review manual sync to compare local and cloud changes before choosing what to keep."
            else if (manual.autoBackup.enabled)
                "Automatic backup is on. Refresh checks the latest complete backup."
            else
                "Refresh checks the latest complete backup. Signing in and app startup never upload training data.",
            modifier = Modifier.semantics { stateDescription = backupStatusLabel(manual.status) },
        )
        manual.latest?.let { latest ->
            AccountSection(
                "LATEST COMPLETE CLOUD BACKUP",
                "${completionTime(latest.completedAtEpochMillis)}\n${countSummary(latest.entityCounts)}"
            )
        }
        if (manual.autoBackup.supported)
            AutoBackupSetting(
                manual.autoBackup,
                enabled = backupAvailable && !manual.signOutBusy,
                onChange = onAutoBackupChange,
            )
        failure?.let {
            CloudBackupError(
                it,
                revealActionFailure = manual.feedbackFailureReason != null,
                failureVersion = manual.feedbackFailureVersion
            )
        }
        Button(
            onClick = onSync,
            enabled = backupAvailable && !manual.busy && !manual.signOutBusy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("REVIEW MANUAL SYNC")
        }
        Text(
            if (manual.autoBackup.enabled)
                "Review manual sync downloads the latest complete backup to compare changes. Only confirming the preview can merge or change training data on this device."
            else
                "Review manual sync downloads the latest complete backup to compare changes. Only confirming the preview can merge, upload, or change training data on this device.",
            style = MaterialTheme.typography.bodyMedium
        )
        Button(
            onClick = onBackup,
            enabled = backupAvailable && !manual.busy && !manual.signOutBusy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("BACK UP NOW")
        }
        Button(
            onClick = onRestore,
            enabled =
                backupAvailable && manual.latest != null && !manual.busy && !manual.signOutBusy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("PREVIEW WHOLE-BACKUP RESTORE")
        }
        Text(
            "Restore replaces all included training data with the latest complete cloud backup after review and a long press. Exactly one local undo is kept. Restore and undo never change the cloud backup.",
            style = MaterialTheme.typography.bodyMedium
        )
        if (manual.undoAvailable)
            Button(
                onClick = onUndo,
                enabled = backupAvailable && !manual.busy && !manual.signOutBusy,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("PREVIEW ONE UNDO")
            }
        TextButton(
            onClick = onRefresh,
            enabled = !manual.busy && !manual.signOutBusy,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("REFRESH BACKUP STATUS")
        }
        if (manual.busy)
            Text(
                "Manual operation in progress",
                modifier =
                    Modifier.semantics {
                        liveRegion = LiveRegionMode.Polite
                        stateDescription = "Busy"
                    }
            )
        manual.feedback
            ?.takeIf { failure == null && manual.feedbackFailureReason == null }
            ?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )
            }
    }
}

@Composable
private fun CloudBackupError(
    reason: BackupFailureReason,
    revealActionFailure: Boolean,
    failureVersion: Long
) {
    val message = backupFailureMessage(reason)
    val causeRequester = remember { BringIntoViewRequester() }
    LaunchedEffect(reason, revealActionFailure, failureVersion) {
        if (revealActionFailure) {
            // Wait for the new heading to be placed; the whole card can exceed a large-text
            // viewport.
            withFrameNanos {}
            causeRequester.bringIntoView()
        }
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier =
            Modifier.fillMaxWidth().semantics(mergeDescendants = true) {
                error(message)
                liveRegion = LiveRegionMode.Assertive
                stateDescription = "Backup failed"
            },
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                message,
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.bringIntoViewRequester(causeRequester).semantics { heading() }
            )
            cloudFailureRecovery(reason)?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

@Composable
private fun AutoBackupSetting(
    state: AutoBackupState,
    enabled: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier =
                Modifier.fillMaxWidth()
                    .toggleable(
                        value = state.enabled,
                        enabled = enabled && (state.canEnable || state.enabled),
                        role = Role.Switch,
                        onValueChange = onChange,
                    )
                    .heightIn(min = 48.dp)
                    .semantics { stateDescription = if (state.enabled) "On" else "Off" },
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Back up automatically",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
            )
            Switch(
                checked = state.enabled,
                onCheckedChange = null,
                enabled = enabled && (state.canEnable || state.enabled),
            )
        }
        Text(
            when {
                state.needsReview ->
                    "Automatic backup stopped. Your latest changes are only on this device. Refresh backup status, then use Review manual sync or Back up now."
                state.enabled ->
                    "Finished workouts, plan changes and records upload in the background when you are online. Signing out turns this off."
                state.canEnable ->
                    "When on, finished workouts, plan changes and records upload without asking each time. A workout in progress stays on this device."
                else -> "Complete one manual backup first."
            },
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        )
    }
}

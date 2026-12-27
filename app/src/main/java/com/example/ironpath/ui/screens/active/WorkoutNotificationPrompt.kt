package com.example.ironpath.ui.screens.active

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.example.ironpath.notification.canShowNotifications

/** Offers the workout notification while it is off. */
internal data class WorkoutNotificationPrompt(
    val opensSettings: Boolean,
    val onAccept: () -> Unit,
    val onDismiss: () -> Unit,
)

@Composable
internal fun rememberWorkoutNotificationPrompt(
    sessionId: String?,
    onTurnedOn: () -> Unit,
): WorkoutNotificationPrompt? {
    val context = LocalContext.current
    val activity = LocalActivity.current
    var enabled by remember { mutableStateOf(context.canShowNotifications()) }
    var refused by rememberSaveable { mutableStateOf(false) }
    var hiddenForSession by rememberSaveable { mutableStateOf<String?>(null) }

    fun recheck() {
        val nowEnabled = context.canShowNotifications()
        if (nowEnabled && !enabled) onTurnedOn()
        enabled = nowEnabled
    }

    val launcher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            // Without a rationale after a refusal, Android will not show its dialog again.
            refused =
                !granted &&
                    Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    activity?.shouldShowRequestPermissionRationale(
                        Manifest.permission.POST_NOTIFICATIONS
                    ) != true
            recheck()
        }
    // Covers a change made in system settings.
    LifecycleResumeEffect(Unit) {
        recheck()
        onPauseOrDispose {}
    }

    if (sessionId == null || enabled || hiddenForSession == sessionId) return null
    val opensSettings = refused || Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU
    return WorkoutNotificationPrompt(
        opensSettings = opensSettings,
        onAccept = {
            if (!opensSettings) {
                launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } else {
                context.startActivity(
                    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                        .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                )
            }
        },
        onDismiss = { hiddenForSession = sessionId },
    )
}

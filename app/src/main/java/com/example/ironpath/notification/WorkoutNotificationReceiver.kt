package com.example.ironpath.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Handles the notification's buttons and the end of a rest, also when Android has stopped the app.
 */
@AndroidEntryPoint
class WorkoutNotificationReceiver : BroadcastReceiver() {
    @Inject lateinit var controller: WorkoutNotificationController

    override fun onReceive(context: Context, intent: Intent) {
        val id = intent.getStringExtra(EXTRA_ID) ?: return
        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.Default).launch {
            try {
                when (intent.action) {
                    ACTION_SKIP_REST -> controller.skipRest(id)
                    ACTION_EXTEND_REST -> controller.extendRest(id)
                    ACTION_REST_ENDED -> controller.refresh()
                    ACTION_DISMISSED -> controller.onDismissed(id)
                }
            } catch (_: Exception) {
                // The workout is stored separately. Only this timer change is lost.
            } finally {
                pendingResult.finish()
            }
        }
    }

    companion object {
        const val ACTION_SKIP_REST = "com.example.ironpath.action.SKIP_REST"
        const val ACTION_EXTEND_REST = "com.example.ironpath.action.EXTEND_REST"
        const val ACTION_REST_ENDED = "com.example.ironpath.action.REST_ENDED"
        const val ACTION_DISMISSED = "com.example.ironpath.action.WORKOUT_NOTIFICATION_DISMISSED"
        const val EXTRA_ID = "id"
    }
}

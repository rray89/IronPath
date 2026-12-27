package com.example.ironpath.notification

import android.content.Context
import androidx.core.content.edit
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** Keeps only the latest ID, because only one workout can be active. */
class PreferencesDismissedWorkoutStore
@Inject
constructor(@param:ApplicationContext private val context: Context) : DismissedWorkoutStore {
    private val preferences by lazy {
        context.getSharedPreferences("workout_notification", Context.MODE_PRIVATE)
    }

    override fun isDismissed(sessionId: String): Boolean =
        preferences.getString(DISMISSED_SESSION, null) == sessionId

    override fun markDismissed(sessionId: String) =
        preferences.edit { putString(DISMISSED_SESSION, sessionId) }

    private companion object {
        const val DISMISSED_SESSION = "dismissed_session"
    }
}

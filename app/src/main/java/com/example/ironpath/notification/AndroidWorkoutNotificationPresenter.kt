package com.example.ironpath.notification

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.ironpath.MainActivity
import com.example.ironpath.R
import com.example.ironpath.ui.theme.Primary
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

class AndroidWorkoutNotificationPresenter
@Inject
constructor(@param:ApplicationContext private val context: Context) : WorkoutNotificationPresenter {
    private val manager = NotificationManagerCompat.from(context)

    override fun canPost(): Boolean = context.canShowNotifications()

    override fun post(content: WorkoutNotificationContent) {
        // Repeated here because lint requires the check beside notify().
        if (
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        // Default importance keeps it out of the "silent" group, which some lock screens hide.
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(
                    CHANNEL_ID,
                    NotificationManagerCompat.IMPORTANCE_DEFAULT
                )
                .setName("Workout in progress")
                .setDescription("Your next set and rest timer during a workout")
                .setSound(null, null)
                .setVibrationEnabled(false)
                .setShowBadge(false)
                .build()
        )
        manager.notify(NOTIFICATION_ID, build(content))
    }

    override fun cancel() = manager.cancel(NOTIFICATION_ID)

    internal fun build(content: WorkoutNotificationContent): Notification {
        val builder =
            NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification_barbell)
                .setColor(Primary.toArgb())
                .setContentTitle(content.title)
                .setContentText(content.text)
                .setCategory(NotificationCompat.CATEGORY_WORKOUT)
                .setContentIntent(openActiveIntent())
                .setDeleteIntent(
                    actionIntent(WorkoutNotificationReceiver.ACTION_DISMISSED, content.sessionId)
                )
                // Before Android 14 an ongoing notification cannot be swiped away.
                .setOngoing(Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
                .setOnlyAlertOnce(true)
                .setRequestPromotedOngoing(true)
                .setShortCriticalText(content.chipText)
                .setTimeoutAfter(content.timeoutMillis)
                .setShowWhen(content.rest != null)
        content.rest?.let { rest ->
            // The system draws the countdown, so the app does not post every second.
            builder
                .setWhen(rest.endsAt)
                .setUsesChronometer(true)
                .setChronometerCountDown(true)
                .addAction(
                    0,
                    "Skip rest",
                    actionIntent(WorkoutNotificationReceiver.ACTION_SKIP_REST, rest.setId)
                )
                .addAction(
                    0,
                    "+30 s",
                    actionIntent(WorkoutNotificationReceiver.ACTION_EXTEND_REST, rest.setId)
                )
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
            // One segment per exercise, as long as its number of sets.
            builder.setStyle(
                NotificationCompat.ProgressStyle()
                    .setProgressSegments(
                        content.setsPerExercise.map {
                            NotificationCompat.ProgressStyle.Segment(it).setColor(Primary.toArgb())
                        }
                    )
                    .setProgress(content.loggedSets)
            )
        } else {
            builder.setProgress(content.setsPerExercise.sum(), content.loggedSets, false)
        }
        return builder.build()
    }

    private fun openActiveIntent(): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            MainActivity.openActiveIntent(context),
            PENDING_INTENT_FLAGS,
        )

    private fun actionIntent(action: String, id: String): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            0,
            Intent(context, WorkoutNotificationReceiver::class.java)
                .setAction(action)
                .putExtra(WorkoutNotificationReceiver.EXTRA_ID, id),
            PENDING_INTENT_FLAGS,
        )

    internal companion object {
        const val CHANNEL_ID = "active_workout"
        const val NOTIFICATION_ID = 1
        private const val PENDING_INTENT_FLAGS =
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    }
}

internal fun Context.canShowNotifications(): Boolean =
    NotificationManagerCompat.from(this).areNotificationsEnabled()

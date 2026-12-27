package com.example.ironpath.notification

import android.app.Notification
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Checks the built notification without posting it, so no permission or device state is needed. */
@RunWith(AndroidJUnit4::class)
class AndroidWorkoutNotificationPresenterTest {
    private val presenter =
        AndroidWorkoutNotificationPresenter(ApplicationProvider.getApplicationContext())

    private val resting =
        WorkoutNotificationContent(
            sessionId = "session",
            title = "Next: Squat, set 2 of 3",
            text = "Target 5 reps @ 62.5 kg · 1 of 5 sets logged",
            rest = RestCountdown("set-1", endsAt = 90_000L),
            chipText = null,
            loggedSets = 1,
            setsPerExercise = listOf(3, 2),
            timeoutMillis = 60_000L,
        )

    @Test
    fun rest_countsDownWithoutTheApp_andOffersBothActions() {
        val notification = presenter.build(resting)

        assertEquals(90_000L, notification.`when`)
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertTrue(notification.extras.getBoolean(Notification.EXTRA_CHRONOMETER_COUNT_DOWN))
        assertEquals(listOf("Skip rest", "+30 s"), notification.actions.map { it.title.toString() })
        assertEquals(60_000L, notification.timeoutAfter)
        assertNotNull(notification.contentIntent)
        assertNotNull(notification.deleteIntent)
    }

    @Test
    fun betweenRests_hasNoCountdownOrActions() {
        val notification = presenter.build(resting.copy(rest = null, chipText = "1/5"))

        assertFalse(notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER))
        assertFalse(notification.extras.getBoolean(Notification.EXTRA_SHOW_WHEN))
        assertEquals(0, NotificationCompat.getActionCount(notification))
    }

    @Test
    fun canBeSwipedAway_onEveryVersion() {
        val ongoing = presenter.build(resting).flags and Notification.FLAG_ONGOING_EVENT != 0

        // Only Android 14 and later let the person swipe away an ongoing notification.
        assertEquals(Build.VERSION.SDK_INT >= 34, ongoing)
    }

    @Test
    @SdkSuppress(minSdkVersion = 36)
    fun android16Qpr1_acceptsBothStatesAsLiveUpdates() {
        // Android 16.0 lacks this kind of request. It arrived in 16 QPR1 (API 36.1).
        assumeTrue(Build.VERSION.SDK_INT_FULL >= API_36_1)
        val active = presenter.build(resting.copy(rest = null, chipText = "1/5"))

        assertTrue(presenter.build(resting).hasPromotableCharacteristics())
        assertTrue(active.hasPromotableCharacteristics())
        assertEquals("1/5", active.shortCriticalText)
    }

    @Test
    fun liveUpdate_isRequestedOnEveryVersion() {
        assertTrue(NotificationCompat.isRequestPromotedOngoing(presenter.build(resting)))
    }

    @Test
    fun restEndAlarm_isSetForARest_andRemovedWithTheNotification() {
        val inOneHour = System.currentTimeMillis() + 3_600_000L

        presenter.scheduleRestEnd(RestCountdown("set-1", inOneHour))
        assertNotNull(presenter.restEndIntentOrNull())

        presenter.cancel()
        assertNull(presenter.restEndIntentOrNull())
    }

    private companion object {
        const val API_36_1 = 3_600_001
    }
}

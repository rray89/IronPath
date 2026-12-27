# IronPath live workout PRD

A rest timer between sets, and one notification that shows the workout in progress. From
Android 16 QPR1 (API 36.1) the notification asks to be a [Live Update](https://developer.android.com/develop/ui/compose/notifications/live-update),
so it can appear on the lock screen and as a status bar chip.

## Rest timer

- Logging a set (a weight and a repetition count) starts a 90-second rest, measured from the time
  that set was completed. Clearing and entering a set again counts as completing it again.
- There is no rest when every set is logged.
- Active shows the time left above the exercises. **+30 S** adds 30 seconds and **SKIP** ends the
  rest. The timer disappears at zero. It never blocks logging another set.
- The timer is calculated from the stored completion time, so it continues after the screen or the
  app is recreated. Only a skip or an extension is held in memory; if Android stops the app during a
  rest, that rest goes back to 90 seconds.

## Workout notification

- It exists only while a workout is in progress. It starts from the person's own action, and
  completing the workout removes it.
- It names the next set: the first unlogged set after the one logged last, then any earlier
  unlogged set. It also shows the target and how many sets are logged.
- During a rest it counts down and offers **Skip rest** and **+30 s**. At zero the countdown and
  those buttons disappear, also when the app is in the background or stopped.
- When every set is logged, it asks the person to complete the workout in the app. The notification
  cannot complete a workout.
- Tapping it opens Active. On an account or backup screen it only brings the app forward, so it
  does not interrupt a review.
- It makes no sound and does not vibrate.
- If the person swipes it away, it does not return during that workout.
- It disappears three hours after the last logged set, or after the start if nothing is logged.
- Its text stays correct if Android stops the app: the system draws the countdown, and the next set
  can only change when the person logs one.

## Permission

- Android 13 and later need permission to show notifications. The app asks only when the person
  taps **TURN ON** in the row shown on Active during a workout.
- If Android will not ask again, the button becomes **OPEN SETTINGS**.
- **NOT NOW** hides the row for that workout. The rest timer in the app works without permission.

## Limits of this version

- No foreground service. One exact alarm at the end of each rest updates the notification. Android
  grants it without asking, but Google Play allows `USE_EXACT_ALARM` only for alarm, timer and
  calendar apps, so review it before any Play release. If the person turns off exact alarms on
  Android 12, the countdown can run below zero until the app next updates.
- Android 16.0 has no Live Update request of this kind, so it shows the ordinary notification.
- No sound or vibration at the end of a rest, and no setting for the rest length.
- Android and the phone's manufacturer decide whether the notification is promoted. Otherwise it is
  an ordinary ongoing notification with the same content.
- Nothing is sent over the network, and no workout data is stored outside the workout database.

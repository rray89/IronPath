# Feat11.4.7 Automatic backup

After a workout finishes, IronPath uploads it without being asked again. The person turns
this on once in Account & Backup. It exists only in the `authpreview` build. The product
rules are in the [V5 PRD](ironpath-v5-menu-account-backup-prd.md).

## How it works

1. Each weight or repetition typed during a workout is saved in Room at once, as before.
2. Finishing the workout writes the history and raises a local revision number in the same
   database transaction.
3. A small observer sees that the revision is ahead of the last complete backup and asks
   WorkManager to run a job.
4. When the device is online, the job reads the current data and uploads one full snapshot
   through the existing backup protocol.
5. Room records which revision that snapshot covered.

## Design choices

**Room is the to-do list.** There is no separate table of pending uploads. "The revision is
ahead of the last backup" already means "something is not sent", and it is saved together
with the data. If the app dies between saving a workout and queueing the job, the next start
notices the difference and queues it.

**Repeating a job is safe.** A phone can lose the reply after the server finished the upload.
Each snapshot has a content digest and each complete backup has a generation number. On a
retry the job looks at the cloud first. If its own snapshot is already there, it records the
success and uploads nothing. The server accepts a new backup only if the generation is still
the one the job saw, so two devices cannot overwrite each other.

**Upload whole snapshots, not single sets.** The server format has no place for a workout in
progress. Sending each set would need a new format and new security rules. A snapshot costs
more bytes, but it is bounded, already tested and easy to restore.

**Upload only.** Merging can change data on the device, so it still needs a person. The job
stops when the cloud has a version this device has not reviewed, when the data shrank by more
than half, or after an undo.

**One job at a time.** Jobs share one unique WorkManager name. A job that has not started
reads the newest data when it runs, so a second one is not needed. A job that is already
running may have missed the change, so one follow-up is added. A running upload is never
replaced, because that would leave a half-finished upload on the server.

**The opt-in is checked again when the job runs**, because a job can wait for hours. It is
tied to the account that gave it and ends at sign-out.

| Result | Examples | What the job does |
| --- | --- | --- |
| Done | uploaded, already uploaded, turned off | finishes |
| Try again | offline, quota, server error, data changed meanwhile | waits 30 seconds, then doubles, up to 20 retries |
| Needs a person | unreviewed cloud version, big data drop, no access | stops and says so on the screen |

## Known limits

- If an upload is cut off and the data then changes, the server keeps the old upload's slot
  for up to 24 hours. The job keeps retrying past that. Manual
  backup and sync also have to wait during that time. Removing this limit needs a rules
  change.
- Android decides the exact time. Battery saving can delay a job.
- The "stopped" message is on the Account & Backup screen only; there is no notification.
- Turning the switch off does not cancel an upload that has already started.

## Verification

JVM tests cover the retry, duplicate, conflict, account, undo and data-drop rules, the
observer, the opt-in store and the retry limit. A Compose test covers the switch, its states
and 200% font size. WorkManager itself is not covered by an automated test: the project's
device tests run on the debug build, which does not contain it.

### Device checks

These need the configured `authpreview` build and a real account. Checks 2 to 4 passed on a
Seeker on 2026-12-27, along with restore, undo and manual sync.

| Check | Result |
| --- | --- |
| 1. Before any backup, the switch is disabled | Not run: the test account already had a backup |
| 2. Finish a workout; the latest cloud backup shows the new counts | Passed, uploaded after 18 seconds |
| 3. Change data offline, end the app process, reconnect without opening the app | Passed with a record edit, uploaded about 7 seconds after the network returned |
| 4. Edit a record several times quickly | Passed, five edits made one upload |
| 5. Sign out keeping data, change a record, then sign in; nothing uploads and the switch is off | Not run; covered by JVM tests |
| 6. Back up from a second installation, then change data here; automatic backup stops for review | Not run; covered by JVM tests |

Uploads during long standby, and between a restore and its undo, were not checked on a device.

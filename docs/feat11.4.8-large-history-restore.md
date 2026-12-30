# Feat11.4.8 Backup and restore with a long history

A backup holds at most six chunks of 750 KB. That is about 400 workouts of six exercises and
four sets, with their weekly plans: roughly two years at four workouts a week. This change adds
a way to create and time such a history, and fixes two problems the first measurement found.
The backup format, the Firestore rules and the product behavior do not change.

## What the measurement found

**Encoding took minutes.** To see whether the next row still fitted a chunk, the encoder built
the whole chunk again for every row, about 18,000 times for a full backup. It now adds up the
size of each row. The same encoding also runs at every start of a signed-in app whose backup is
up to date, several times for each backup, and after a restore.

**Checking a full backup ran out of memory.** The decoder kept every row as a JSON tree and then
joined them all into one text to compare its digest. An API 29 emulator allows an app 48 MB, and
the check failed there. The decoder now converts one chunk at a time and feeds the digest row by
row. The encoder does the same.

The bytes and digests are identical, so existing backups stay valid. A test compares them with a
plain implementation at every chunk limit from 700 to 1,500 bytes.

## Results

400 workouts, API 29 managed emulator on an Apple M1 Max. These are emulator numbers; no
physical device has been measured yet.

| Step | Before | After |
| --- | --- | --- |
| Encode the backup once | 222 s | 0.3 s |
| Restore into an empty profile | failed, out of memory | completed |
| - check the backup (`Verify`, two of the three checks) | - | 0.6 s |
| - write to Room (`WriteLocal`) | - | 0.5 s |
| - finish (`FinishRestore`) | - | 0.6 s |
| Status check, as at app start (`RefreshStatus`) | not reached | 0.6 s |

"After" is the median of three runs, "before" a single run. The restore used a backup held in
memory, so it includes no download.

The local Firestore emulator served the same backup in 0.2 seconds. That says nothing about a
real network.

On the CI machine the same emulator allows an app only 16 MB, and 400 workouts do not fit. There
the device test restores 100 workouts in two chunks. With 48 MB or more it restores all 400, so
run it on such a device after changing the codec.

## Create and time a history in the private preview build

The made-up data lives in `src/syntheticHistory`. Only `authpreview` and the tests include it.

```bash
adb shell am start -n com.example.ironpath.authpreview/com.example.ironpath.dev.SyntheticHistoryActivity --ei workouts 70
adb logcat -s SyntheticHistory BackupTiming
```

- Choose 1 to 400 workouts. Running it again with a larger number adds the missing ones.
- It refuses a profile that holds any other training data, or a workout in progress.
- Only adb can open it: the activity requires a permission that installed apps cannot get.
- It writes to the device only. Uploading still needs a confirmed backup, unless automatic
  backup is on, so turn that off first.
- `BackupTiming` lines contain a phase name and milliseconds, never training or account data.

| Phase | Measures |
| --- | --- |
| `Network` | one HTTP request; add them up for a download |
| `Verify` | decoding and checking the backup; a restore preview logs it twice, for three checks |
| `WriteLocal` | the undo record and the Room transaction |
| `FinishRestore` | from the commit until the result is ready |
| `RefreshStatus` | the local check at app start and after changes |
| `PrepareBackup`, `PublishBackup` | the backup review and the confirmed upload |

Use a separate test account: only the two latest backups are kept, so test uploads push out
older ones. After clearing local data, restore before adding more. The app does not let a
cleared profile back up over a cloud backup it has not restored.

## Not measured yet

- A physical device and a real network.
- The lowest amount of memory that is enough for a full backup, somewhere from 16 to 48 MB.
- How long Home takes to appear at app start with a long history.

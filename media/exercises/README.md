# Exercise pictures

The app downloads these files when a person opens a workout preview. They are not packaged in the APK.

- `v1/<name>-thumb.png`: 192 px thumbnail for a list row, about 3 KB.
- `v1/<name>.gif`: 640 px, two poses, for the large view, about 32 KB.

The app reads them at a fixed commit (`REVISION` in `ExerciseMediaCatalog.kt`), so a URL never changes
its content and can be cached without checking again. To change a picture, commit the new file first, then
point `REVISION` to that commit.

## Credit and license

The drawings are from [Everkinetic](https://github.com/everkinetic/data), created by Greg Priday, under
[Creative Commons Attribution-ShareAlike 4.0 International](https://creativecommons.org/licenses/by-sa/4.0/).

They were modified for IronPath: cropped, recolored from black on white to white on dark gray, resized, and
the two poses combined into one animation. The files in this folder are shared under the same license, which
applies to this folder only and not to the app's code.

| File | Everkinetic drawing |
| --- | --- |
| `barbell-bench-press` | [Bench Press](https://github.com/everkinetic/data/blob/main/src/images-web/bench-press-1.png) |
| `tricep-dips` | [Tricep Dips using Body Weight](https://github.com/everkinetic/data/blob/main/src/images-web/tricep-dips-using-body-weight-1.png) |
| `weighted-pull-ups` | [Pull Ups](https://github.com/everkinetic/data/blob/main/src/images-web/pull-ups-1.png) |
| `barbell-curls` | [Biceps Curls with Barbell](https://github.com/everkinetic/data/blob/main/dist/png/0211-relaxation.png) |
| `barbell-squats` | [Barbell Squat](https://github.com/everkinetic/data/blob/main/src/images-web/barbell-squat-1.png) |
| `romanian-deadlift` | [Romanian Dead Lift](https://github.com/everkinetic/data/blob/main/src/images-web/romanian-dead-lift-1.png) |
| `calf-raises` | [Standing Calf Raises using Machine](https://github.com/everkinetic/data/blob/main/src/images-web/standing-calf-raises-using-machine-1.png) |
| `incline-dumbbell-press` | [Incline Dumbbell Press](https://github.com/everkinetic/data/blob/main/src/images-web/incline-dumbbell-press-1.png) |
| `dumbbell-lateral-raises` | [Lateral Dumbbell Raises](https://github.com/everkinetic/data/blob/main/src/images-web/lateral-dumbbell-raises-1.png) |
| `tricep-rope-pushdowns` | [Triceps Pushdown with Rope and Cable](https://github.com/everkinetic/data/blob/main/src/images-web/triceps-pushdown-with-rope-and-cable-1.png) |
| `deadlift` | [Barbell Dead Lifts](https://github.com/everkinetic/data/blob/main/src/images-web/barbell-dead-lifts-1.png) |
| `lat-pulldowns` | [Wide Grip Lat Pull Down](https://github.com/everkinetic/data/blob/main/src/images-web/wide-grip-lat-pull-down-1.png) |
| `dumbbell-incline-flys` | [Incline Dumbbell Fly's](https://github.com/everkinetic/data/blob/main/src/images-web/incline-dumbbell-flys-1.png) |
| `leg-press` | [Leg Press](https://github.com/everkinetic/data/blob/main/src/images-web/leg-press-1.png) |
| `hammer-curls` | [Biceps Hammer Curl with Dumbbell](https://github.com/everkinetic/data/blob/main/src/images-web/bicep-hammer-curl-with-dumbbell-1.png) |
| `push-ups` | [Push Ups](https://github.com/everkinetic/data/blob/main/src/images-web/push-ups-1.png) |
| `shoulder-press` | [Dumbbell Shoulder Press](https://github.com/everkinetic/data/blob/main/src/images-web/dumbbell-shoulder-press-1.png) |
| `walking-lunges` | [Walking Lunges](https://github.com/everkinetic/data/blob/main/src/images-web/walking-lunges-1.png) |

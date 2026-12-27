# IronPath exercise pictures PRD

Drawings that show how an exercise is done, in the workout preview. This starts the "workout
image/video instruction generation" item that the V4 PRD deferred, with existing drawings only:
nothing is generated.

## Behavior

- Each exercise row in the workout preview shows a small drawing. Tapping the row opens a large one
  that alternates between the start and end positions.
- The large file is requested only when the person opens it. The small drawing stands in while it
  loads.
- An exercise without a drawing of the same movement shows an icon and cannot be tapped. A similar
  exercise's drawing is not used in its place. 19 of the 31 catalog exercises have one.
- If the large drawing cannot be loaded, the app says so and offers **TRY AGAIN**.
- If animations are turned off in Android settings, the drawing plays once and stops.
- Pictures never block starting a workout.
- The large view credits Everkinetic and links to the license.

## Design choices

| Choice | Why | Cost |
| --- | --- | --- |
| Two files for each exercise | A row needs about 3 KB; the large animation is about 32 KB | Two files to keep in step |
| Look up by exercise name | No database, migration or backup change | A renamed exercise needs a new match |
| URL with a fixed commit | Content behind a URL never changes, so the cache never has to ask again | A new picture needs an app update |
| Coil's memory and disk caches | Going back to a workout needs no second download, even offline | Up to 2% of free disk space |
| Files in this repository | No server or account | GitHub may limit heavy traffic; a public launch needs a CDN |

Coil stays at 3.4.0. Newer versions need newer Kotlin or Compose libraries than the app uses.

## Limits of this version

- Only the workout preview has pictures. Active, plan review and history do not.
- The preview has few rows and loads all of them at once. A long list should use a lazy list, so
  that rows off screen cancel their requests.

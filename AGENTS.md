# Working on IronPath

Read the file that covers your change before you start:

| File | Read it before |
| --- | --- |
| [PRODUCT.md](docs/PRODUCT.md) | changing or asking about what the app should do |
| [SECURITY.md](docs/SECURITY.md) | touching accounts, backup, AI providers, stored data, logs or screenshots |
| [DESIGN.md](docs/DESIGN.md) | changing anything a person sees |
| [testing-strategy.md](docs/testing-strategy.md) | any feature or bug fix; read all of it |

The rules below apply to every change.

## Sources of truth

- Before changing product behavior, read `README.md`, the PRD named by the task or active
  feature, and any earlier PRD whose behavior you touch. The merged baseline named by the
  current `README.md` is `docs/ironpath-v4-ai-planning-prd.md`. A task-approved later PRD
  replaces older scope only where it says so.
- Dependency and plugin versions live in `gradle/libs.versions.toml`. Add or update them there,
  not in module build files.

## Build and verify

- Use the Gradle wrapper with JDK 21. Android Studio is optional; the command-line SDK,
  platform-tools and managed devices are enough. The app compiles to JVM target 11, with min
  SDK 29 and compile and target SDK 36.
- Build or install debug: `./gradlew assembleDebug` or `./gradlew installDebug`
- Static and build gates:
  `./gradlew spotlessCheck :app:lintDebug :app:lintBenchmarkRelease assembleDebug assembleRelease`
- Unit and core-coverage gates:
  `./gradlew testDebugUnitTest createDebugUnitTestCoverageReport verifyCoreCoverage -PenableCoverage`
- API 29 suite:
  `./gradlew pixel2Api29DebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.notClass=com.example.ironpath.accessibility.PlatformAccessibilityChecksTest`
- API 29 coverage:
  `./gradlew :app:createPixel2Api29DebugAndroidTestCoverageReport -PenableAndroidTestCoverage`
- API 29 and 36 matrix, for nightly and release only:
  `./gradlew :app:productionMatrixGroupDebugAndroidTest`
- Other focused, API 36, Baseline Profile, benchmark and nightly commands are in
  `docs/testing-strategy.md`. Choose by its risk and execution matrices; do not run every
  device suite for every change.
- Local Sonar analysis is optional. It needs both coverage XML reports, and `SONAR_TOKEN`,
  `SONAR_HOST_URL`, `SONAR_PROJECT_KEY` and `SONAR_ORGANIZATION` exported:

  ```bash
  ./gradlew :app:assembleDebug sonar -Dsonar.projectKey="$SONAR_PROJECT_KEY" -Dsonar.organization="$SONAR_ORGANIZATION" -Dsonar.coverage.jacoco.xmlReportPaths=coverage/unit/report.xml,coverage/android/report.xml
  ```

## Tests

- Every feature and bug fix needs production-level tests. Start with a failing test and follow
  the feature risk matrix, Definition of Done, execution matrix, and coverage, accessibility
  and performance policies in `docs/testing-strategy.md`.
- Choose every layer that applies: JVM domain and ViewModel tests; real Room DAO, transaction
  and migration tests; isolated Compose tests; navigation tests; and a critical journey in the
  real app.
- Where relevant, cover happy, empty, validation, error, boundary-time, duplicate or concurrent
  action, and recreation behavior.
- Every new interactive component needs semantic label and state coverage. A layout change
  needs a 200% font-scale test.
- A coverage report names the layer that produced it. JVM rankings are limited to the hard core
  scope. API 29 instrumented coverage and future unified or new-code views are informational
  and never replace the behavior-suite gates.
- No feature is complete until Spotless, lint, debug and release assembly, the applicable
  device tests and the core coverage gates pass.

## Architecture and test seams

- One activity with Compose and four tabs. All entity IDs are UUIDs; persistence rules are in
  the PRDs.
- Owned production classes use constructor injection. Reserve Hilt modules for third-party
  objects and interface bindings.
- JVM tests construct subjects directly. Use Hilt for graph, startup and instrumented
  integration tests, not as the default JVM test harness.
- Shared Hilt bindings must compile in debug and release. Release-only bindings must compile
  and resolve in release; debug-only bindings must compile and resolve in debug. Applicable
  debug bindings must also resolve through API 29 startup or journey coverage.
- Keep debug-only providers, transports and configuration UI in debug sources; test fixtures
  and overrides in test or androidTest sources; and benchmark presentation or seeding hooks in
  benchmark-only source sets. Put any temporary store in the narrow non-production source set
  that owns its workflow. All must stay out of the production release variant; only an
  explicitly shared seam may use an inert release implementation.
- `MainActivity` installs AndroidX SplashScreen before `super.onCreate` and enables
  edge-to-edge. The first launch in a process holds the logo for at least one second from
  activity creation. Wait for the first committed destination, including non-loading Home
  content, for up to two seconds in total. The timeout releases drawing only. Report fully
  drawn separately for new launches into Entry, Home or recovery, excluding saved-state
  restores.
- The app uses `Theme.IronPath`, without an action bar, from `res/values/themes.xml`.

## Device policy

- Seeker is the default physical target for local instrumented and smoke tests. Confirm it
  appears as `device` in `adb devices -l`; if several targets are attached, set `ANDROID_SERIAL`
  for the command, and never hardcode the serial in the repository.
- On a physical device whose app data must be kept, do not use Gradle/UTP-managed connected
  instrumentation, including `connectedDebugAndroidTest`, `connectedAndroidTest`,
  `connectedCheck`, or connected profile or benchmark tasks: runner cleanup can uninstall the
  app. Build the APKs, use `adb install -r`, and run only verified isolated test classes through
  `am instrument`, following `docs/testing-strategy.md`. Never clear or uninstall the installed
  app as test cleanup. Connected profile and benchmark tasks need a disposable device.
- If Seeker is absent, offline or unauthorized, use `./gradlew pixel2Api29DebugAndroidTest`.
  API 36 accessibility, adaptive-layout and performance coverage uses the managed `pixel8Api36`
  target, following the matrix in `docs/testing-strategy.md`, not the default feature loop.

## Pull requests and branches

| Change | PR title | Branch |
| --- | --- | --- |
| Feature | `feat<id>: short description` | `feat/feat<id>-short-title` |
| Follow-up | `feat<id>.<subid>: short description` | `feat/feat<id>.<subid>-short-title` |
| Bug | `bug<id>: short description` | `bug/bug<id>-short-title` |

A follow-up keeps the feature's existing ID and takes the next sub-number; do not start a new
main ID for it.

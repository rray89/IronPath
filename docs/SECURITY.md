# Security and privacy rules

These rules summarize the PRDs and [firebase/README.md](../firebase/README.md). Where another
guide is stricter, follow that guide.

## Never publish

- Real workout data, account details, tokens, user IDs or a filled-in `google-services.json`.
  Use made-up data in tests, screenshots, logs and examples.
- Service-account keys, Firebase CLI tokens or App Check debug tokens. They never belong in
  the app, `firebase/` or CI.
- The live Firebase project's identifiers. Keep the `authpreview` configuration outside the
  repository; the build rejects a path inside it.

## Protect the person's data

- Signing in uploads nothing. Every upload needs its own confirmation, except automatic backup
  after the person turns it on. That opt-in is off by default, covers one account on one device
  and ends at sign-out.
- Keep Firestore deny-by-default and limited to the owner. Test a rules change with
  `./gradlew firebaseRulesTest`. CI never uses the live project.
- Keep Android cloud backup off, and device transfer limited to the workout database and the
  onboarding flag. Planning rules (what to avoid or go light on) can hint at an injury: they stay
  on this device, outside backup and transfer, and go when sign-out removes local data.
- Treat anything from an AI model or the network as untrusted. Validate it before it reaches
  the database.
- Exercise drawings come from this repository on GitHub over HTTPS. The app sends no account,
  plan or workout data with a request, but GitHub can see the IP address and which drawing was asked
  for. Keep these addresses in code; never load one from a plan, AI output or a backup.
- Do not log tokens, user IDs, email addresses, plan or backup contents, or raw provider errors.

## Keep test features out of release

- Remote AI, demo accounts and their settings live in debug sources only.
- A developer's AI key stays in memory. Never write it to the database, preferences, logs or
  source.
- Remote AI is off by default and never receives workout history, records or past loads. It
  receives the planning rules (areas and exercises to avoid or go light on, and the suggested
  numbers). It receives no notes, with one exception: DeepSeek can receive Training Notes for a single
  request, after a confirmation that previews the exact text and starts unchecked every time.

## On a physical device

Do not run connected instrumentation, or clear or uninstall the app, on a device whose data
should be kept. The full rule is in [AGENTS.md](../AGENTS.md#device-policy).

## Report a security problem

Open an issue that says you found one, without the details or any personal data. The
maintainer will arrange a private way to send the rest.

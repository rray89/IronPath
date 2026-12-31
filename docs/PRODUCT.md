# Product principles

Use these to settle a product question. They summarize the PRDs, which hold the full rules;
where the two differ, the PRD wins. For how it looks, see [DESIGN.md](DESIGN.md); for what to
protect, see [SECURITY.md](SECURITY.md).

## What it is

IronPath is a local-first Android app for planning one training week, running the workouts
and reviewing what was done. It is a portfolio project, not a production fitness service.

## Principles

1. **The person accepts every plan.** AI and the rule-based planner only propose, and
   nothing is saved before the person accepts. Code validates an AI draft, and validates it
   again when it is accepted.
2. **It works without an account or a network.** The database on the device is the source of
   truth. An account is optional and never needed to train.
   Exercise drawings are an extra: without a connection the row shows an icon instead.
3. **Never lose or replace work silently.** An active workout is not discarded without asking.
   A restore shows a preview first and can be undone once.
4. **Show what happened.** A missed workout stays not completed. A record comes from a set the
   person logged or typed in, and only when they choose to save it.
5. **AI has a fallback.** When on-device AI is unavailable, the rule-based planner still works.
6. **Rules are the person's own.** Every limit on a plan is visible before generating and can
   be changed. Only what they choose to avoid blocks a plan. The app says what it adjusted and
   why, when a weight is only a default, and which notes it could not use.
7. **One week at a time.** Weeks run Monday to Sunday. Accepting a new week archives the old one.

## Out of scope

- Medical advice, diagnosis or injury treatment
- An autonomous coach or a coaching chat
- Accounts, cloud backup and remote AI in release builds. Accounts and backup exist only in
  the debug demo and the private `authpreview` build; remote AI is a debug experiment.
- Real-time sync, and background merging of cloud changes. The private `authpreview` build has
  opt-in automatic backup, which only uploads.
- Wearables and Health Connect
- Social features, subscriptions and billing
- iOS and web

## Which PRD to read

| PRD | Covers |
| --- | --- |
| [MVP](ironpath-mvp-prd.md) | the core loop, state rules and data model |
| [V2](ironpath-v2-prd.md) | editing a plan during review; editing and deleting records |
| [V3](ironpath-v3-prd.md) | workout preview, log detail, records saved from a workout |
| [V4](ironpath-v4-ai-planning-prd.md) | AI planning |
| [V5](ironpath-v5-menu-account-backup-prd.md) | menu, account and backup |
| [Exercise pictures](ironpath-exercise-pictures-prd.md) | drawings in the workout preview |
| [Live workout](ironpath-live-workout-prd.md) | rest timer and the workout notification |

A later PRD replaces an earlier one only where it says so.

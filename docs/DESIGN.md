# Design rules

The full design system, "Kinetic Precision", is in
[IronPath Kinetic v2](IronPath%20Kinetic%20v2.md). Read all of it before a visual or
interaction change. This page adds what that file does not say.

- **Text comes from the PRD.** Figma and Stitch exports contain garbled characters and old
  names, such as "Dashboard" for Home.
- **Dark only.** No light theme, dynamic color or Material You.
- **Values live in code**, under `app/src/main/java/com/example/ironpath/ui/theme/`. Reuse
  them before adding a color or text style. The main button is `GreenGradientButton`, a
  gradient from `#8EFF71` to `#2FF801` at 135 degrees.
- **Navigation.** The tabs are Home, Plan, Active and History, in that order. There is no
  "This Week" screen: accepting a plan returns to Home. The top bar and menu follow the
  [V5 PRD](ironpath-v5-menu-account-backup-prd.md).
- **Accessibility.** Give every interactive component a label and a state, and check a layout
  change at 200% font scale.
- Color reference: [screenshot](Screenshot%202026-03-30%20at%201.10.13%E2%80%AFAM.png). The Figma
  team library has 12 screens; its plan limits MCP calls.

---
name: ux-review
description: UX review of a step that changes what the owner sees, on design concepts and on screenshots. Used only through the ux-reviewer role.
---

Review the design concepts you are given, or the implemented screens: every screenshot (download a CI run's `screenshots-…` artifact outside the repository) with the texts and code behind them.

Walk realistic tasks as the owner, at least: capturing at the till, finding an old receipt, notes, trash, export and import, first use; also in dark mode, at very large font size and one-handed. For each task, first list every screen in order with its exact text (numbers consistent across screens), and each failure case the same way; then report friction, confusion, risky moments, missing feedback and long-term annoyances by task step.

Check every text against the UI text rule and the screens against the UI consistency rule (CLAUDE.md). Propose ideas as the `step-review` skill allows.

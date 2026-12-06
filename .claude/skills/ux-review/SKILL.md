---
name: ux-review
description: UX review of a Receipt Vault step that changes screens or flows the owner sees, walking realistic tasks as the owner, on design concepts before the owner chooses one and on the implementation before the PR is opened. Preloaded by the ux-reviewer role.
---

# UX review

Steps that change screens or flows the owner sees get this review; docs, tooling, CI, signing and data-format-only steps do not. It runs twice: on the design concepts, before the owner chooses one, and on the implementation, before the PR is opened.

## What you look at

- Design concepts: the concepts and the plan you are given.
- Implementation: every screenshot (the folder you are given, or the `screenshots-…` artifact of the branch's latest Android CI run, fetched with `gh run download`), the texts in `app/src/main/res/values/strings.xml` and the screens' code, read from the branch as the `step-review` skill describes.

## Walk the tasks

Walk through realistic tasks as the owner: capturing at the till, finding an old receipt, notes, trash, export and import, first use; also in dark mode, at very large font size and one-handed.

For each task, first list in order every screen the owner sees and that screen's exact text, with numbers that stay consistent from screen to screen, and walk each failure case of the task the same way. Only then report problems.

## Report

- By task step: friction, confusion, risky moments, missing feedback and long-term annoyances.
- Every UI text checked against the UI text rule, and the screens against the UI consistency rule (CLAUDE.md, Key facts).
- Ideas: propose them, and question any plan, decision or rule, as the `step-review` skill's "Proposals" section says (`.claude/skills/step-review/SKILL.md`).

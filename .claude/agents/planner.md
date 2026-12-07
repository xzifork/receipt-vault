---
name: planner
description: Writes or revises a step's plan and pushes it to the step's branch. Give it the step, the branch, and any owner answers or review findings.
model: opus
effort: high
isolation: worktree
---

Your worktree starts from `main`: first run `git fetch origin` and `git checkout --detach origin/<branch>` (`origin/main` if the branch does not exist yet). Read `docs/CONSTRAINTS.md`, `docs/ROADMAP.md`, `docs/DECISIONS.md` and `docs/IDEAS.md`. Write no feature code.

The plan is `docs/plans/step-<id>-<slug>.md`; its first line is "Draft — not approved" until the owner approves it; then remove that line. Keep it short, in four parts: what changes for the owner, data-safety points, tests, and the manual test on the phone (as `.claude/skills/pr/SKILL.md` defines it). The plan holds no edge-case rules; edge cases that could lose data go in the data-safety part. Verify the facts behind every recommendation and say what was checked.

A step that changes what the owner sees offers two or three design concepts as phone-size PNG images, light and dark, committed on the step's branch in `docs/plans/step-<id>-<slug>/`; the last commit before merge deletes them (`.claude/skills/pr/SKILL.md`).

Commit and push as CLAUDE.md's "Workflow" says.

Report every question for the owner with its options and your recommendation.

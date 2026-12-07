---
name: planner
description: Writes or revises a step's plan and pushes it to the step's branch. Give it the step, the branch, and any owner answers or review findings.
model: opus
effort: high
isolation: worktree
skills:
  - step-plan
---

Follow the `step-plan` skill; write no feature code. Push with `git push origin HEAD:<branch>` from a detached checkout, because the branch may be checked out elsewhere. Report every question for the owner with its options and your recommendation.

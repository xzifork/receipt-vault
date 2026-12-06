---
name: step-plan
description: Write or revise the plan of a Receipt Vault roadmap step in docs/plans/. Use for every step marked "plan mode" in docs/ROADMAP.md, before any implementation. Preloaded by the planner role; used only through it.
---

# Plan

A step marked "plan mode" in `docs/ROADMAP.md` starts with a plan, and nothing of it is implemented until the owner approves the plan.

- The file is `docs/plans/step-<id>-<slug>.md` on the step's branch. Its first line is "Draft — not approved" until the owner approves the plan; the line is removed then.
- For a step that changes screens or flows the owner sees, the plan offers two or three design concepts for the owner to choose from.
- Verify every fact behind a recommendation at its source and say what was checked.
- Short, in four parts: what changes for the owner, data-safety points, tests, and the manual test on the phone.
- No per-step edge-case rules, in the plan or in any other doc: rare edge cases are the coordinator's call (CLAUDE.md, Orchestration).

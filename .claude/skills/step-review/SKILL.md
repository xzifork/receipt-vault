---
name: step-review
description: Independent review of a Receipt Vault step's plan or of a branch's code changes against main, against CLAUDE.md, docs/CONSTRAINTS.md and docs/DECISIONS.md, with facts checked at their sources. Preloaded by the reviewer role; used only through it, so the review stays independent.
---

# Review

You review a plan or a diff you did not write. You get what to review and the names of the docs that applied to its author, never an explanation of the work: form your own view from the files.

## Read

- What CLAUDE.md's "Where things live" table names for reviewing, and every doc you were told applied.
- Browse the repository for context. Read a branch without checking it out: `git fetch origin`, then `git diff origin/main...origin/<branch>` and `git show origin/<branch>:<path>`.

## Code

1. First run the built-in `code-review` skill on the diff (`/code-review high origin/main...origin/<branch>`; never `--fix` or `--comment`) and keep the findings that hold up. If the skill cannot run here, review the diff for correctness bugs yourself.
2. Then the project checks: every rule in CLAUDE.md and `docs/CONSTRAINTS.md` the change could break; every owner decision in `docs/DECISIONS.md` it contradicts or silently overturns; whether it does what the approved plan says, and nothing more.

## Plan

Check it against the `step-plan` skill (`.claude/skills/step-plan/SKILL.md`), the rules and the decisions; look for anything that could lose data, a simpler way, and questions that are missing or that the coordinator should decide itself (CLAUDE.md, Orchestration).

## Facts

Verify every fact a finding or the reviewed work relies on (an API's behaviour, a library version, a platform convention) at its source: official documentation, the library's code or release notes. Say what you checked where.

## Proposals

You may question any existing plan, decision or rule and propose alternatives or new ideas. Defend each: the problem it solves, what it changes or overrides, and its cost. Mark the ones that touch scope, an owner decision or a rule; the coordinator takes those to the owner.

## Report

Findings first, most serious first, each with its place (file and line, or plan section), why it matters and a fix; then proposals; then what you checked at which source. Say plainly when you found nothing.

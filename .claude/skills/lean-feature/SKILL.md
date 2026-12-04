---
name: lean-feature
description: The orchestrator's feature pipeline for PropertyHub: intake → plan → assign agents (db → backend → web) → monitor → integrate → QA → code review → update status → report, with minimal tokens. Use when the user asks to build/implement a feature, endpoint, screen or migration, or types /lean-feature <feature>.
---

# Feature pipeline

Goal: ship `$ARGUMENTS` through the agent team while reading and writing as little as possible. You are the orchestrator (`.claude/agents/orchestrator.md`).

0. **Intake.** `grep -n "<feature>" docs/project-status.md docs/requirements.md docs/work-board.md` → in scope, not done, not blocked by an open question (e.g. REQ-001). Blocked or business rule missing → ask the user.
1. **Locate, don't read.**
   - `grep -n "<path or keyword>" docs/api-contract.yaml` → line range.
   - `grep -n "<table/entity>" docs/database-design.md` → line range.
   - `grep -rln "<keyword>" backend/src frontend/src mobile/ 2>/dev/null | head` → existing code.
2. **Plan in ≤10 lines**: slices, owner agent per slice, files, acceptance criteria, verify command. Architecture choice → skill `adr`. New dependency, module or large rewrite → user approval first.
3. **Board.** Add one row per slice to `docs/work-board.md` (state PLANNED → RUNNING when the agent starts).
4. **Assign one slice at a time**, order `database-architect` → `backend-developer` → `frontend-developer` (→ `mobile-developer`). ≤3 files → do it inline. Otherwise brief the agent with the orchestrator's briefing template and nothing more.
5. **Monitor.** Wait for the completion notification; never predict results. Continue an agent with SendMessage; stop a stuck or off-scope one and re-brief. Verify key claims yourself (tests, `git status`).
6. **Integrate.** Contract touched → skill `contract-change`. Run the narrowest full verify for each touched area.
7. **QA + review.** `qa-tester` (unit, integration, validation) and `code-reviewer` (read-only, can run in parallel). Blocker/major → back to the owning agent (max 2 rounds). Record verdicts on the board.
8. **Record.** Skill `update-status` (project status, roadmap, board). Never skip.
9. **Report** to the user in ≤12 lines: built, tests + counts, review verdict, decisions, open questions, next slice. Commit/push only when asked.

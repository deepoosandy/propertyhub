---
name: update-status
description: Update PropertyHub progress tracking after ANY change (code, schema, docs, config, agents): docs/project-status.md, the roadmap status table and docs/work-board.md. Use at the end of every task, slice or agent hand-back, or when the user types /update-status.
---

# Update project status

## Automatic: never wait to be asked (user rule, 2026-12-05)
The orchestrator runs this skill **on its own, every time** one of these happens, before replying to the user. The user should never have to ask "update the project status and work board".
- An agent is started or resumed (board row RUNNING / IN REVIEW / fix round), **before** the agent starts.
- An agent reports (built, QA verdict, review verdict, fix round done).
- The orchestrator re-runs tests (record the real counts), changes code/docs/config itself, or resolves a conflict.
- A decision or requirement is made (user answer, ADR, interpretation).
- A commit, push, merge or PR merge changes the git state (update the **Git** line and the board's **Now** line).
If the user asks anyway, check that both files already match reality and say so; don't redo work. Updating the files is automatic; committing and pushing them still needs the user's request (CLAUDE.md §12).

Edit only the lines that changed; never rewrite the files. Use `grep -n` to find them.

1. **`docs/project-status.md`**
   - "As of" date at the top → today.
   - §1 Summary: milestone status emoji and approx. completion % (by scope, not effort).
   - §2 Test status: latest real counts per suite (run, failed, **skipped**) and date. Never copy an agent's count without having run it yourself; a skipped suite is NOT VERIFIED.
   - §3 Milestone section: move finished items from **Remaining** to **Done** (one line each: what + key files/migration + date); add new **Known gaps** / **Open question** lines the task surfaced.
   - §5/§6 Decisions needed and next steps: add or remove items.
2. **`docs/development-roadmap.md`**: status table row, only if a milestone changed state or its one-line summary is now wrong.
3. **`docs/work-board.md`**: close the task row (state DONE / BLOCKED / DROPPED, outcome, QA + review verdicts); move it to **Recent** and keep only the last 15 there.
4. Requirement clarified by the user → also `docs/requirements.md` (confirmed vs open).
5. Check: `grep -n "Remaining" -A3` the touched milestone and make sure nothing you just finished is still listed.

Report one line: "Status updated: <milestone> <old% → new%>, <n> items done, <n> new gaps".

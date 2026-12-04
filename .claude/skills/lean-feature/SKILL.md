---
name: lean-feature
description: Implement one PropertyHub feature with minimal tokens — targeted context, one agent per layer, short reports. Use when the user asks to build/implement a feature, endpoint, screen or migration, or types /lean-feature <feature>.
---

# Lean feature workflow

Goal: ship `$ARGUMENTS` while reading and writing as little as possible.

0. **Check status and requirements.** `grep -n "<feature>" docs/project-status.md docs/requirements.md` → confirm it is in scope, not already done, and not blocked by an open question (e.g. REQ-001). Blocked → stop and ask the user.
1. **Locate, don't read.** Find only the relevant spots:
   - `grep -n "<path or keyword>" docs/api-contract.yaml` → note line range.
   - `grep -n "<table/entity>" docs/database-design.md` → note line range.
   - `grep -rln "<keyword>" backend/src frontend/src mobile/ 2>/dev/null | head` → existing code.
2. **Plan in ≤8 lines**: layers touched (db / backend / web / mobile), files to create/edit, tests. If a business rule is missing from the docs, ask the user — don't assume.
3. **Execute one layer at a time**, order db → backend → web/mobile. Do it inline if small (≤3 files); otherwise brief the matching agent (`database-architect`, `backend-developer`, `frontend-developer`, `mobile-developer`) with this template and nothing more:
   ```
   Task: <one sentence>
   Contract: docs/api-contract.yaml L<a>-<b>
   Schema: docs/database-design.md L<c>-<d>
   Files: <paths to create/edit>
   Done when: <acceptance criteria>; tests pass.
   Report: changed files, test result, open issues (≤10 lines).
   ```
4. **Verify** with the narrowest test command (single module/test class, quiet flags). Use `qa-tester` only if the user asks or the feature spans layers.
5. **Record progress** (you, not the agents): from the agents' **Status update** lines, edit only the affected bullets in `docs/project-status.md` (move items from Remaining to Done, update test status and the date) and the roadmap status table if a milestone changed state. If a requirement was clarified, update `docs/requirements.md`.
6. **Report** to the user in ≤10 lines: changed files, tests run + result, remaining issues. If an API or schema changed, update just that doc section.

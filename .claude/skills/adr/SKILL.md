---
name: adr
description: Record or amend a PropertyHub architecture decision (ADR) in docs/architecture.md §4. Use when choosing between technical options (libraries, storage, auth, module boundaries, protocols), when the user approves a technical choice, or when an existing ADR changes.
---

# Architecture decision record

1. `grep -n "^### ADR-" docs/architecture.md` → next number, or the ADR to amend.
2. Business rule involved, or a new dependency / module / microservice → the **user** decides (AskUserQuestion with a recommended option first). Pure technical choice inside approved scope → the orchestrator decides.
3. New ADR: insert after the last ADR, same style:
   ```
   ### ADR-0NN <Title> (accepted | proposed | open: needs decision)
   <Context in 1–2 sentences.> <Decision.> <Consequences and what would make us revisit it.> Decided <date> by <user | orchestrator>.
   ```
   Amendment: append to the existing ADR `**Amended <date> (<who>):** <what changed and why>`; never delete history.
4. Propagate in the same change: affected area `CLAUDE.md`, `docs/database-design.md`, `docs/api-contract.yaml`, `backend/pom.xml` / `frontend/package.json` (approved dependencies only).
5. An ADR that answers an open question → remove it from `docs/architecture.md` §6 and `docs/project-status.md` §5.
6. Then skill `update-status`.

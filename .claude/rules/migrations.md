---
paths:
  - "backend/src/main/resources/db/migration/**"
  - "docs/database-design.md"
---

# Database migrations

- Owner: `database-architect` (or the orchestrator for ≤3-file changes). Follow `docs/database-design.md` §1 conventions.
- File names `V{yyyyMMddHHmm}__{module}_{desc}.sql`; reference data in idempotent `R__*_seed.sql`.
- **Never edit a migration that has been applied** to any shared database (anything pushed to `main` or deployed): add a new one. Unpushed, never-deployed migrations may still be fixed.
- Every index names the query it serves; FKs only within a module.
- Update the changed section of `docs/database-design.md` in the same change; verify with Testcontainers (Colima) before reporting done.

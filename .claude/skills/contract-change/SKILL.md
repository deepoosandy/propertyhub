---
name: contract-change
description: Change the PropertyHub REST API contract (docs/api-contract.yaml) and keep backend, web types, MSW mocks and mobile in sync. Use whenever an endpoint, schema, field, enum or error code is added, changed or removed.
---

# API contract change

The contract is the source of truth (ADR-005): change it first, then the code on both sides, in the same task.

1. **Edit only the affected part** of `docs/api-contract.yaml` (`grep -n` the path or schema). Keep naming, error `code`s (Problem Details) and pagination (`page`, `size` ≤ 50) consistent with nearby endpoints.
2. **Breaking change?** (removed/renamed field, new required field, changed type or enum value removed) → orchestrator approval; prefer additive changes.
3. **Backend:** controller + DTO records match the contract exactly; `@WebMvcTest` covers new status codes and authz.
4. **Web:** `cd frontend && npm run -s gen:api` (never hand-edit `src/shared/api/generated/`); add or update the MSW handler in `src/mocks/` to return contract-shaped data (no invented fields); fix type errors.
5. **Mobile** (once scaffolded): `npm run gen:api` there too.
6. **Verify both sides:** backend `./mvnw -q verify` (Colima for Testcontainers); web `npm run -s lint && npm run -s test && npm run -s build`.
7. Note the change in the task report (paths, codes) so the orchestrator records it.

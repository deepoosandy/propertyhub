---
paths:
  - "docs/api-contract.yaml"
  - "frontend/src/shared/api/**"
  - "frontend/src/mocks/**"
  - "backend/src/main/java/**/web/**"
---

# API contract

- `docs/api-contract.yaml` is the source of truth. Any endpoint, schema, field, enum or error-code change follows skill `contract-change` (contract → backend → `npm run gen:api` → MSW mocks → verify both sides) in the same task.
- Never hand-edit `frontend/src/shared/api/generated/`. Mocks return only contract-shaped data.
- Breaking changes need orchestrator approval.

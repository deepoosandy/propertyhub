# PropertyHub — Work Board

Owned by the **orchestrator** (`.claude/agents/orchestrator.md`). Every task given to an agent gets a row **before** the agent starts and is closed with its outcome when it ends. What is built overall lives in `docs/project-status.md`; this board tracks who is doing what.

States: PLANNED · RUNNING · IN REVIEW (QA / code review) · CHANGES REQUESTED · DONE · BLOCKED · DROPPED
Verdicts: QA = PASS / FAIL / NOT VERIFIED / not run · Review = APPROVE / CHANGES REQUESTED / not run

## Active

| ID | Task | Milestone | Agent | State | Started | Notes |
|---|---|---|---|---|---|---|
| T-004 | Listing CRUD + lifecycle (create/edit/submit, photos, amenities) | 4 | backend-developer | PLANNED | | Must follow REQ-002: submit → PENDING_REVIEW; brokers must be VERIFIED; owners 1 free active listing |
| T-005 | QA + code review of T-001/T-002 (media upload, schema) | 4 | qa-tester, code-reviewer | PLANNED | | Never reviewed: built before QA/review was part of the pipeline |
| T-007 | JSON snapshot tests for API responses, then drop `spring.jackson.use-jackson2-defaults` (review nit from T-006) | 3 | backend-developer | PLANNED | | Low priority; also remove redundant `spring-boot-starter-test` from pom |

## Recent (last 15)

| ID | Task | Agent | State | Finished | QA | Review | Outcome |
|---|---|---|---|---|---|---|---|
| T-006 | Upgrade backend to Spring Boot 4.2.0 (ADR-013) | backend-developer | DONE | 2026-12-04 | PASS (orchestrator re-run: 142 tests, 0 skipped; app starts) | APPROVE (2 doc fixes applied, 2 nits → T-007) | No API/schema change |
| T-003 | Agent team: orchestrator, code reviewer, skills, rules, work board | orchestrator (inline) | DONE | 2026-12-04 | n/a | not run | Agents, skills and rules in `.claude/`; this board created |
| T-002 | Media module: `POST /api/v1/media`, variants, local storage | backend-developer | DONE | 2026-12-04 | not run | not run | 121 backend tests pass (0 skipped); see T-005 |
| T-001 | Listing + media schema, provisional amenity seed | orchestrator (inline) | DONE | 2026-12-04 | not run | not run | Migrations verified on MySQL 8 (Testcontainers) |

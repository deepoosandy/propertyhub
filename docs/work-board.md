# PropertyHub — Work Board

Owned by the **orchestrator** (`.claude/agents/orchestrator.md`). Every task given to an agent gets a row **before** the agent starts and is closed with its outcome when it ends. What is built overall lives in `docs/project-status.md`; this board tracks who is doing what.

States: PLANNED · RUNNING · IN REVIEW (QA / code review) · CHANGES REQUESTED · DONE · BLOCKED · DROPPED
Verdicts: QA = PASS / FAIL / NOT VERIFIED / not run · Review = APPROVE / CHANGES REQUESTED / not run

## Active

Plan agreed 2026-12-04: finish milestone 4 (property APIs), then milestone 6 (Broker CRM). Moderation approve/reject and broker verification are pulled forward from milestone 7 because REQ-002 makes listings and brokers unusable without them.

| ID | Task | Milestone | Agent | State | Started | Notes |
|---|---|---|---|---|---|---|
| T-004 | Listing CRUD + lifecycle: create/edit/submit, photos, amenities, my listings | 4 | backend-developer → qa-tester, code-reviewer | IN REVIEW | 2026-12-04 | Built; orchestrator re-run 314 backend tests (0 skipped) incl. 70 QA media tests |
| T-015 | Media fixes from T-005: decode memory guard (max(w,h) subsampling, concurrency limit), per-user upload rate limit (429 `MEDIA_RATE_LIMITED`, contract), one over-size code, `MEDIA_EMPTY` assert, unused statuses/cleanup follow-up, seed row alias | 4 | backend-developer | PLANNED | | Starts after T-004 review. Also: global 409 for optimistic-lock conflicts (now 500). From QA: case-sensitive enum CHECKs + UNIQUE (owner_user_id, checksum_sha256) via NEW migration; PNG/WebP orientation (low). First copy QA tests from the worktree |
| T-008 | Moderation (minimal): review queue, approve/reject listings, verify brokers + audit (`moderation_actions`) | 4 (from 7) | database-architect → backend-developer | PLANNED | | Needed so listings can go live and brokers can post |
| T-009 | Public search + property details + contact reveal + shortlist + `/amenities` | 4 | backend-developer | PLANNED | | FULLTEXT, filters, area normalisation |
| T-010 | Web: marketplace, post-property wizard, my listings, admin moderation on the real API | 5 | frontend-developer | PLANNED | | After T-004/T-008/T-009; keep MSW mocks in sync |
| T-011 | Enquiries: `POST /properties/{id}/enquiries`, received/sent lists, enquiry → lead upsert | 6 | database-architect → backend-developer | PLANNED | | Rules from architecture.md §3.4 + database-design crm: one lead per (poster, buyer phone); same phone + property max once per 24 h |
| T-012 | CRM backend: leads pipeline, activities, follow-ups, site visits, dashboard | 6 | backend-developer | PLANNED | | Contract `/crm/*` |
| T-013 | Notifications (minimal): outbox, SMS/email adapters, new-enquiry alert, follow-up reminders | 6 | backend-developer | PLANNED | | |
| T-014 | `/crm` web area: design + build (leads, pipeline, follow-ups, visits, dashboard) | 6 | frontend-developer | PLANNED | | Mockup `mockups/web/crm-leads.dc.html` |
| T-007 | JSON snapshot tests, then drop `spring.jackson.use-jackson2-defaults` | 3 | backend-developer | PLANNED | | Low priority |

## Recent (last 15)

| ID | Task | Agent | State | Finished | QA | Review | Outcome |
|---|---|---|---|---|---|---|---|
| T-005 | QA + code review of T-001/T-002 (media upload, schema) | qa-tester, code-reviewer | DONE | 2026-12-04 | PASS (70 tests added, merged) | CHANGES REQUESTED → T-015 | 2 major (decode memory, upload rate limit) |
| T-006 | Upgrade backend to Spring Boot 4.2.0 (ADR-013) | backend-developer | DONE | 2026-12-04 | PASS (orchestrator re-run: 142 tests, 0 skipped; app starts) | APPROVE (2 doc fixes applied, 2 nits → T-007) | No API/schema change |
| T-003 | Agent team: orchestrator, code reviewer, skills, rules, work board | orchestrator (inline) | DONE | 2026-12-04 | n/a | not run | Agents, skills and rules in `.claude/`; this board created |
| T-002 | Media module: `POST /api/v1/media`, variants, local storage | backend-developer | DONE | 2026-12-04 | not run | not run | 121 backend tests pass (0 skipped); see T-005 |
| T-001 | Listing + media schema, provisional amenity seed | orchestrator (inline) | DONE | 2026-12-04 | not run | not run | Migrations verified on MySQL 8 (Testcontainers) |

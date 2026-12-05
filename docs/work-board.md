# PropertyHub — Work Board

Owned by the **orchestrator** (`.claude/agents/orchestrator.md`). Every task given to an agent gets a row **before** the agent starts and is closed with its outcome when it ends. What is built overall lives in `docs/project-status.md`; this board tracks who is doing what.

States: PLANNED · RUNNING · IN REVIEW (QA / code review) · CHANGES REQUESTED · DONE · BLOCKED · DROPPED
Verdicts: QA = PASS / FAIL / NOT VERIFIED / not run · Review = APPROVE / CHANGES REQUESTED / not run

## Active

Plan agreed 2026-12-04: finish milestone 4 (property APIs), then milestone 6 (Broker CRM). Moderation approve/reject and broker verification are pulled forward from milestone 7 because REQ-002 makes listings and brokers unusable without them.

**Now (2026-12-05):** Broker CRM started on `feature/broker-crm` (from `main` after PR #8). T-011 RUNNING (backend). T-013 RUNNING in an isolated worktree. T-014 design DONE. CRM access rules: REQ-003. `feature/search-shortlist` (T-009, T-010, T-020) pushed, PR pending: merge it before the CRM web work (T-014). Local apps stopped.

| ID | Task | Milestone | Agent | State | Started | Notes |
|---|---|---|---|---|---|---|
| T-019 | Contact reveal `GET /properties/{id}/contact` (auth, rate limit, reveal log) | 4 | backend-developer | PLANNED | | Split from T-009; may need product-owner rules (daily reveal limit, who can reveal) |
| T-011 | CRM part 1: all `crm` tables (enquiries, leads, lead_activities, follow_ups, site_visits) + `POST /properties/{id}/enquiries` (logged-in or OTP), lead upsert per (poster, buyer phone), 24 h rule, `/me/enquiries/received\|sent`, `EnquiryCreated` event | 6 | backend-developer | RUNNING | 2026-12-05 | Progress 00:17: code, migration, contract and tests written; running the suite. REQ-003; notifications listener in T-013; branch from `main` → merge `feature/search-shortlist` after it lands |
| T-012 | CRM backend: leads pipeline, activities, follow-ups, site visits, dashboard | 6 | backend-developer | PLANNED | | Contract `/crm/*`; access = VERIFIED brokers via `subscription.api.EntitlementApi` stub (REQ-003 r1); manual leads (r2); stage rules r4–r7; city-aware leads (r8). Close design gaps: leads filters source/city + sort, lead `city`, `lostReason`(+note), interested properties, dashboard stage counts + visits this week, `SiteVisit` rating/note stored, `Enquiry.leadId`, CRM error codes, 409 duplicate lead returns existing id |
| T-013 | Notifications module (REQ-004): outbox table + dispatcher job, SMS (MSG91 templates) + in-app channels, `NotificationApi`, in-app endpoints `/me/notifications*`; event listeners for enquiries/follow-ups wired after T-011/T-012 merge | 6 | backend-developer (isolated worktree) | RUNNING | 2026-12-05 | Runs in parallel with T-011 in a separate worktree; orchestrator merges |
| T-014 | `/crm` web area + owner enquiry inbox: build (design done, see below) | 6 | frontend-developer | PLANNED | | Needs T-012 + `feature/search-shortlist` merged; design: `docs/design/flows/crm.md`, `screens/crm.md`, `screens/enquiry-inbox.md` |
| T-017 | Orphan-media cleanup job (statuses UPLOADED/FAILED/ORPHANED reserved, only PROCESSED written); optional PNG/WebP orientation | 4 | backend-developer | PLANNED | | From T-015 items 12, 15 + re-review: before prod, check/remove duplicate (owner, checksum) rows before V202612042100 applies; dedup lookup must ignore status once FAILED/ORPHANED are written; document that rejected uploads count toward the rate limit |
| T-021 | Contract additions requested by T-010: `rejectionReason`/`rejectionNote`/`expiresAt` on `PropertySummary` (drop per-row GET in My listings), `BrokerProfile.verificationRequestedAt`; later: amenity filter on search, reason-code catalogue endpoint | 4 | backend-developer → frontend-developer | PLANNED | | Additive; after T-020 fix round |
| T-007 | JSON snapshot tests, then drop `spring.jackson.use-jackson2-defaults` | 3 | backend-developer | PLANNED | | Low priority |

## Recent (last 15)

| ID | Task | Agent | State | Finished | QA | Review | Outcome |
|---|---|---|---|---|---|---|---|
| T-014a | CRM + enquiry inbox screen design (docs only) | frontend-developer | DONE | 2026-12-05 | n/a | not run | 3 design docs; 6 contract gaps → T-012; 7 product questions → REQ-003 r4–r8 |
| T-020 | `GET /admin/users` (q, role, brokerVerification; deleted users hidden; fair PENDING order) | backend-developer | DONE | 2026-12-05 | PASS (+7 tests; orchestrator re-run 599, 0 skipped) | APPROVE after fix round | Migration V202612050000; backend tests now run in UTC |
| T-010 | Web on the real API + admin review queue, decision dialog, broker verification, shortlist page, my-listings statuses | frontend-developer | DONE | 2026-12-05 | PASS (+16 QA tests; 77/77 ×3) + live Playwright run on real backend | APPROVE after fixes (MSW removed from prod build; mocks match backend) | Real-backend dev mode default; readable validation errors |
| T-009 | Search (`GET /properties`), `/amenities`, shortlist, `isShortlisted` | backend-developer | DONE | 2026-12-04 | PASS (+14 tests; orchestrator re-run 552, 0 skipped) | APPROVE (minors fixed in fix round) | Inactive-locality listings hidden; shared 400 `VALIDATION_FAILED` for bad params; 10,000-result window |
| T-016 | Flaky web test `LoginPage.test.tsx` (enquire while signed in) | orchestrator (inline) | DONE | 2026-12-04 | 16/16 web runs green after fix | not run | Root cause: MSW mock accepted only the latest access token, so a refresh/login response race signed the app out; mock now keeps all session tokens like real JWTs |
| T-018 | Moderation follow-ups (no self-moderation, reinstate restores status, ADMIN_PHONES check, clean listing.api, decision version, RENEW guard, no DRAFT queue, expiry skips deleted) | backend-developer | DONE | 2026-12-04 | PASS (orchestrator re-run 490, 0 skipped) | APPROVE (3 nits fixed by orchestrator) | REQ-002 rules 8–9; migration V202612042330 |
| T-008 | Moderation: review queue, approve/reject/suspend/reinstate, broker verification, audit, 90-day expiry job, RENEW | backend-developer | DONE | 2026-12-04 | PASS (+10 tests) | APPROVE (minors → T-018) | REQ-002 rules 1–9 enforced |
| T-015 | Media fixes from T-005 review + QA | backend-developer | DONE | 2026-12-04 | PASS (orchestrator re-run 384, 0 skipped) | APPROVE (2 minor + 1 nit → T-017) | Memory guard, rate limit, strict CHECKs, UNIQUE dedup |
| T-004 | Listing CRUD + lifecycle (create/edit/submit, photos, amenities, my listings) | backend-developer | DONE | 2026-12-04 | PASS (+55 tests) | APPROVE after fix round | REQ-002 rules 1–4 enforced |
| T-005 | QA + code review of T-001/T-002 (media upload, schema) | qa-tester, code-reviewer | DONE | 2026-12-04 | PASS (70 tests added, merged) | CHANGES REQUESTED → T-015 | 2 major (decode memory, upload rate limit) |
| T-006 | Upgrade backend to Spring Boot 4.2.0 (ADR-013) | backend-developer | DONE | 2026-12-04 | PASS (orchestrator re-run: 142 tests, 0 skipped; app starts) | APPROVE (2 doc fixes applied, 2 nits → T-007) | No API/schema change |
| T-003 | Agent team: orchestrator, code reviewer, skills, rules, work board | orchestrator (inline) | DONE | 2026-12-04 | n/a | not run | Agents, skills and rules in `.claude/`; this board created |
| T-002 | Media module: `POST /api/v1/media`, variants, local storage | backend-developer | DONE | 2026-12-04 | not run | not run | 121 backend tests pass (0 skipped); see T-005 |
| T-001 | Listing + media schema, provisional amenity seed | orchestrator (inline) | DONE | 2026-12-04 | not run | not run | Migrations verified on MySQL 8 (Testcontainers) |

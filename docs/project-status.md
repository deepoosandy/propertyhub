# PropertyHub — Project Status

**As of:** 2026-12-10 · **Source of truth for milestones:** `docs/development-roadmap.md` · **Requirements:** `docs/requirements.md`

Legend: ✅ Done · 🟡 Partly done · 🔴 Not started · ⚪ Blocked on a decision

## 1. Summary

| # | Milestone | Status | Approx. completion |
|---|---|---|---|
| 1 | Environment and project initialization | 🟡 | 90% |
| 2 | Architecture and database design | 🟡 | 90% (listing rules REQ-002 decided) |
| 3 | Backend foundation | 🟡 | 85% |
| 4 | Property APIs | 🟡 | 85% (schema, photo upload, listing CRUD + lifecycle, moderation, search, shortlist: all QA'd and reviewed); contact reveal (T-019) + staging left |
| 5 | Web frontend | 🟡 | 85% (runs on the real backend; only contact reveal still mocked) |
| 6 | Broker CRM | 🟡 | 95% (backend + web done and verified live; left: MISSED follow-up job; broker-profile form (T-028) and plan limits done, in `main`) |
| 7 | Admin and subscriptions | 🟡 | 85% (payments backend T-027a/b and web checkout T-027c DONE, QA PASS, review APPROVE; Razorpay test mode, live keys pending; T-032 follow-ups next) (admin cities, listing review queue, broker verification, user search: backend + web; plans REQ-005: table + seed + backend T-025 DONE (review APPROVE, QA PASS, fix round done; web T-026 DONE (QA PASS, review APPROVE, fix round done); known gap: REQ-005 r5 pause-on-lapse not built — after the launch offer ends, brokers over 5 listings keep them live and only new submits are blocked), web next, payments blocked on gateway) |
| 8 | Mobile application | 🔴 | 0% |
| 9 | Production deployment | 🟡 | 60% (T-033 deployment setup DONE, QA + review APPROVE: Cloudflare Pages web, Cloudflare DNS/TLS/Access + Authenticated Origin Pulls, 4 GB VPS for API + MySQL, Cloudflare-only firewall, R2 off-site backups, `docs/deploy.md`; T-034 R2 images running; first real deploy waits on the VPS + Cloudflare account; follow-up: per-hostname AOP before staging holds real data) |
| — | REQ-001 Service providers marketplace | ⚪ | Requirements recorded; 10 open questions |

**Overall:** of the core workflow (**Listing → Moderation → Search → Enquiry → Broker CRM → Follow-up → Site Visit**), **Listing, Moderation, Search, Enquiry, Broker CRM, Follow-up and Site Visit** all run end to end on the real backend and web app (CRM verified live 2026-12-05). Contact reveal (T-019) is still mocked. API coverage: **31 of 55** contract operations implemented in the backend.

**Brand (2026-12-06):** the public name is **PropertyHub4U** with the owner's logo and a Navy & Amber palette taken from it (REQ-006); code keeps the name PropertyHub.

**Run locally:** step-by-step guide in `docs/run-locally.md` (2026-12-07).

**Git:** PRs #7–#19 merged to `main` (#18 = broker CRM, #19 = plans + payments backend). `feature/plans` = `main` + plans, payments backend, broker profile form, brand, run-locally guide (`c358059`), pushed 2026-12-07; next: PR to `main`. `feature/payments-web` (from `feature/plans`): commit `61ed9d5` = T-027c web checkout, T-031 simulated payment + lock retry, QA/review docs; pushed, main merged in; PR to `main` next. `feature/deployment` (from `feature/payments-web`): commit `f0b83e1` = T-033 deployment setup + T-034 R2 images; not pushed.

Percentages are estimates by scope, not effort.

## 2. Test status (2026-12-05)

| Suite | Result | Notes |
|---|---|---|
| Frontend unit/component (Vitest) | ✅ 249 / 249 passed (2026-12-10, orchestrator run) | 36 test files |
| Frontend lint (oxlint) | ✅ Clean | |
| Frontend build (tsc + Vite) | ✅ Builds | |
| Backend (`mvnw verify`) | ✅ 1003 run, 0 failed, 0 skipped (2026-12-10, orchestrator run); 0 failed, 0 skipped | Spring Boot 4.2.0; Colima (Testcontainers MySQL), orchestrator run 2026-12-04; all migrations through `V202612042330` apply cleanly; counted by summing `tests=` in surefire XML |
| Live web on real backend (2026-12-04) | ✅ Scripted Playwright run | Owner uploads photos + submits → admin rejects in UI with reason → owner sees reason in My listings → resubmit → admin approves in UI → buyer finds it in search → saves → Saved page; sign-in survives reload (refresh cookie via proxy) |
| Live API smoke (2026-12-04) | ✅ Manual | Local MySQL + backend: owner posts → submit → admin queue → approve (expires +90 days) → public search finds it → buyer shortlists; bad sort → 400 `VALIDATION_FAILED`; address hidden |
| Playwright end-to-end | 🔴 Not set up as a suite | Manual scripted tour of all web pages passed on mock API |
| CI | 🟡 `.github/workflows/backend.yml` exists | No frontend workflow; repo pushed 2026-12-04, first CI run not yet checked |

## 3. Milestone details

### 1. Environment and project initialization: 🟡
Done
- JDK 25 via toolchains, Maven, Node; `.editorconfig`, `.gitignore`; root and per-app `CLAUDE.md`; Claude Code agents/skills/rules (synced with the docs 2026-12-04).
- Git initialised and pushed to `github.com/deepoosandy/propertyhub` (`main`), 2026-12-04. Merged PR branches are deleted automatically (`.github/workflows/delete-merged-branch.yml`).
- Agent team (2026-12-04): main session runs as `orchestrator` (`.claude/settings.json`); specialists `database-architect`, `backend-developer`, `frontend-developer` (now also UI/UX; `ui-ux-designer` merged in), `qa-tester`, `code-reviewer` (new), `mobile-developer` (dormant). Skills `lean-feature`, `update-status`, `adr`, `contract-change`; rules for status, security, migrations, API contract; task tracking in `docs/work-board.md`.

Remaining
- Docker running and `docker compose version` verified (Docker Desktop is usually off; Colima works for Testcontainers).

### 2. Architecture and database design: 🟡
Done
- `docs/architecture.md` (modules, dependency graph, ADRs), `docs/database-design.md`, `docs/api-contract.yaml`, roadmap.
- Design docs: `docs/design/design-system.md`, marketplace-search flow and screens.
- `docs/requirements.md`: REQ-001 service providers (open), REQ-002 listing and moderation rules 1–9 (confirmed 2026-12-04).

Remaining
- Product-owner answers still open: broker plan contents and paid owner plan, payment gateway, Hindi UI, REQ-001. (Moderation policy, broker verification, owner free limit, listing validity, renew, area units: answered, REQ-002.)
- Decisions on ADR-002 (boundary enforcement), ADR-006 (auth), ADR-008 (SEO). ADR-013 decided 2026-12-04: Spring Boot 4. ADR-011 decided 2026-12-06: Razorpay.
- Design flows/screens for CRM, admin, post-property, mobile.

### 3. Backend foundation: 🟡
Done
- Spring Boot app `com.propertyhub`, modules `shared`, `identity`, `location` (later `media`, `listing`, `moderation`, see milestone 4). **Upgraded to Spring Boot 4.2.0** (2026-12-04, T-006): springdoc 3.2.1, Testcontainers 2, Jackson 3 (`spring.jackson.use-jackson2-defaults: true` keeps JSON output identical), Spring Security 7; no API or schema change.
- `shared`: Problem Details error handling, request-ID filter, BaseEntity + JPA auditing, paging, Clock, OpenAPI, security config, in-memory rate limiter.
- `identity`: phone OTP request/verify (MSG91 sender), JWT access + refresh rotation, logout, `/me` (get/update), broker profile, auth rate limits.
- `location`: public cities and localities; admin enable/disable for cities and localities.
- Flyway: `V202612031000__location_init`, `V202612031010__identity_init`, `R__location_seed` (Lucknow, Balrampur; listing validity 90 days, bigha 8,740 / biswa 437 sq ft).
- Module boundaries enforced by ArchUnit `ModuleBoundaryTest` (incl. api packages may not expose their module's internals).
- Local MySQL via `infra/docker-compose.local.yml`.

Implemented endpoints (13 foundation; 26 in total with milestone 4)
- `POST /auth/otp/request`, `/auth/otp/verify`, `/auth/refresh`, `/auth/logout`
- `GET /me`, `PATCH /me`, `PUT /me/broker-profile`
- `GET /cities`, `GET /cities/{citySlug}/localities`
- `GET /admin/cities`, `PATCH /admin/cities/{citySlug}`, `GET /admin/cities/{citySlug}/localities`, `PATCH /admin/cities/{citySlug}/localities/{localitySlug}`

Remaining
- `POST /auth/login` (password login) from the contract.
- Coverage report (exit criterion ≥ 80% on identity application services) not measured.
- Check the first CI run on GitHub.

### 4. Property APIs: 🟡
Done
- Schema (2026-12-04): `media_assets` (`V202612041700__media_init`), `properties`, `property_media`, `amenities`, `property_amenities`, `shortlists` (`V202612041710__listing_init`), verified on MySQL 8 via Testcontainers.

- Amenities: provisional starter list of 31 seeded (`R__listing_amenity_seed.sql`); product owner will add more later.
- `media` module (2026-12-04): `POST /api/v1/media` (JPEG/PNG/WebP ≤ 10 MB, EXIF orientation applied, metadata stripped, JPEG variants 320/640/1280 px, duplicate uploads reused), `StoragePort` + local disk storage, `MediaApi` for other modules; `IdentityApi` (user lookup facade). TwelveMonkeys ImageIO added (approved). 28 new tests.

- `listing` module part 1 (2026-12-04, T-004, QA PASS, review APPROVE after fix round; endpoints below): POST /properties, GET/PUT/DELETE /properties/{id}, submit (→ PENDING_REVIEW), status (pause/resume/sold/rented), PUT photos (own assets only, ≤30, one cover), amenities by applicable type, GET /me/properties; REQ-002 rules (broker must be VERIFIED, owner 1 free active listing via `app.listing.owner-free-active-limit`, non-price edits of live listings re-reviewed); area normalisation; migration `V202612042000__listing_widen_address_line`. Contract: additive error responses, pincode pattern tightened.
- QA of media (T-005): PASS, 70 edge-case tests added. Review: changes requested → T-015.
- Review fix round (T-004 + T-015, 2026-12-04): owner-limit race locked per poster; optimistic-lock conflicts → 409 `VERSION_CONFLICT`; `attributes` bounded (30 keys, depth 3, 4 KB); N+1 removed (batch fetch); decode memory guard (subsample by longer side, max 4 concurrent decodes → 503 `MEDIA_BUSY`); upload rate limit 30/h → 429 `MEDIA_RATE_LIMITED`; single `MEDIA_TOO_LARGE`; prod requires absolute `MEDIA_PUBLIC_BASE_URL`; migration `V202612042100__media_listing_strict_checks` (case-sensitive CHECKs, UNIQUE owner+checksum). QA added 55 listing tests.

- `moderation` module (2026-12-04, T-008 + T-018, QA PASS, review APPROVE): no self-moderation (REQ-002 r8), reinstate restores pre-suspend status (r9, migration `V202612042330`), optional decision `version`, normalised `ADMIN_PHONES`; GET /admin/moderation/properties (queue, oldest submitted first), POST …/decision (APPROVE → ACTIVE for city `listing_expiry_days` = 90; REJECT/SUSPEND need a reason code; REINSTATE), POST /admin/brokers/{id}/verification (ADMIN only); audit rows in `moderation_actions`; hourly expiry job; RENEW of EXPIRED → PENDING_REVIEW (REQ-002 rule 6); admins from `ADMIN_PHONES`. Migrations `V202612042200__moderation_init`, `V202612042300__listing_moderation_fields`. Contract: `rejectionNote`, reason codes, admin error codes.

- Area units: BIGHA/BISWA supported (1 bigha = 20 biswa = 8,740 sq ft) for Lucknow and Balrampur (REQ-002 rule 7, 2026-12-04); cities without factors reject them.

Implemented endpoints (milestone 4, 13)
- `POST /media`
- `POST /properties`, `GET|PUT|DELETE /properties/{publicId}`, `POST /properties/{publicId}/submit`, `POST /properties/{publicId}/status` (PAUSE, RESUME, MARK_SOLD, MARK_RENTED, RENEW), `PUT /properties/{publicId}/media`, `GET /me/properties`
- `GET /admin/moderation/properties`, `POST /admin/moderation/properties/{publicId}/decision`, `POST /admin/brokers/{publicId}/verification`

Known gaps
- Orphan-media cleanup job (statuses UPLOADED/FAILED/ORPHANED reserved), PNG/WebP orientation, duplicate (owner, checksum) check before `V202612042100` reaches a shared DB (T-017).
- Prod Nginx: `client_max_body_size` ≥ 11m and a `/media/` location on the storage volume (milestone 9).
- Prod must set an absolute `MEDIA_PUBLIC_BASE_URL` (startup fails otherwise) and `ADMIN_PHONES`.
- Review queue index `(status, city_id, submitted_at)` if the queue grows.
- Search sort index `(city_id, status, published_at)` and FULLTEXT-before-city-filter cost: revisit when volume grows (ADR-007).

Remaining
- T-009 (done 2026-12-04, QA PASS, review APPROVE): `GET /properties` search (active cities and localities only, max 10,000-result window) (city, localities, type, transaction, price, bedrooms, area sq ft, furnishing, poster type, FULLTEXT `q`; sort relevance/newest/price; stable paging; uses `idx_search_main`/`idx_search_locality`/`ft_title_desc`), `GET /amenities`, `/me/shortlist*` (cap 500, `SHORTLIST_FULL`), `isShortlisted`.
- T-019: contact reveal (`/properties/{id}/contact`, rate-limited).
- Sitemap endpoint, `EntitlementApi` stub (owner paid plan beyond the free listing).
- Staging deployment on the Hostinger VPS.

### 5. Web frontend: 🟡
Done
- Vite + React + TS + Tailwind, TanStack Query, generated API types, MSW mocks.
- Layout with header and mobile bottom navigation; OTP login; route guards by role.
- Home: sliding hero photo banner (6 photos), city picker, locality search, property-type photo tiles, popular localities, post-property call to action.
- Search with filters sheet; property cards; property details with gallery and Call / WhatsApp / Enquire actions; enquiry sheet.
- Post-property 6-step wizard with photos step; My listings; Account.
- Admin: Cities & localities (enable/disable).

- Real backend (2026-12-05, T-010 + T-020): web runs on the real API (dev default; MSW only for enquiries/contact, never in prod builds); admin Listing review (queue, review page, approve/reject/suspend/reinstate with reasons), Broker verification (`GET /admin/users`), Shortlist page, My listings statuses and actions, wizard photo upload + submit, readable validation errors; live Playwright run on the real backend passed.

Remaining
- Enquiry flow on the real API once T-011 is built; contact reveal (T-019).
- Owner enquiry inbox (received/sent enquiries).
- City and locality landing pages (SEO).
- SEO per ADR-008 (undecided); analytics hook.
- Playwright flows (search → details → enquiry; login; post property).
- Lighthouse targets (mobile performance ≥ 85, accessibility ≥ 95) not measured.
- Frontend CI workflow.

Known issues
- Hero photos add about 1.9 MB; consider responsive sizes for phones.
- Hero/tile photos are generic stock (Unsplash), not Lucknow/Balrampur.

### 6. Broker CRM: 🟡
Decided (2026-12-05, REQ-003): every VERIFIED broker gets the full CRM free during launch (one entitlement check, plans can restrict later); owners get an enquiry inbox; brokers can add leads manually (MANUAL, REFERRAL, WALK_IN); one live lead per contact phone per broker.

In progress
- T-011 (done 2026-12-05 after 2 fix rounds: lead city, own-listing check only after OTP, no 24 h answer before OTP, PHONE_NOT_VERIFIED; 673 tests green incl. 18 QA tests; pushed `5367f0b`; migration `V202612051000__crm_init`; new codes ENQUIRY_TOO_SOON, OWN_LISTING_ENQUIRY, OTP_REQUIRED, RATE_LIMITED; rate limits 30/h per IP, 10/h per phone): all `crm` tables, enquiries (logged in or OTP), lead upsert per (poster, buyer phone), same phone + property max once per 24 h, `/me/enquiries/received|sent`, `EnquiryCreated` event.
- T-013 notifications (built and review fixes done; merged to `main` in PR #12; review approved; 2 minor dispatcher fixes in T-012a; REQ-004: SMS via MSG91 + in-app; follow-up reminder at due time + 08:00 IST daily summary).
- T-014 design (done 2026-12-05): `docs/design/flows/crm.md`, `screens/crm.md` (dashboard, leads list/board, lead detail, manual lead, follow-ups, site visits, unverified-broker gate), `screens/enquiry-inbox.md`; contract gaps go to T-012. Stage, visit, lost-reason and archive rules decided (REQ-003 rules 4–8).

Remaining
- T-012a (done 2026-12-05: QA PASS, review APPROVE, fixes in; 742 tests; merged to `main` in PR #16; migration `V202612051200__notification_target_and_inbox`; in-app items stored SENT and shown when due): enquiry SMS + in-app alerts, listing enquiry count, notification links, inbox ordered by due time, 2 dispatcher fixes.
- T-012 (done 2026-12-05: QA PASS and review APPROVE after one fix round; 863 tests; lock waits limited to 5 s; pushed `ffbc407`) `crm` pipeline: leads list/detail, stages, activities, follow-ups, site visits, dashboard, manual leads, `EntitlementApi` stub.
- T-013 `notification` module: outbox, SMS/email adapters, new-enquiry alerts, follow-up reminders.
- T-023 (done 2026-12-05, uncommitted): broker role lifecycle (REQ-003 r9): saving a broker profile grants BROKER (PENDING, posting paused), admin REJECT returns the user to owner; found in the live run (nobody could become a broker before).
- T-014 (done 2026-12-05: QA PASS after one fix round, review APPROVE, live run OK; web 164 tests; fix round uncommitted) `/crm` web build and owner enquiry inbox on the real API (after design and the `feature/search-shortlist` merge).
- Contract paths: `/properties/{id}/enquiries`, `/me/enquiries/*`, `/crm/*`.

### 7. Admin and subscriptions: 🟡
Done
- Admin cities & localities (backend + web).

Remaining
- `moderation`: abuse reports (`/reports`, `/admin/reports`). (Review queue, decisions, broker verification, audit log: done in milestone 4, T-008/T-018.)
- `subscription`: plans, checkout, payment gateway adapter, signed webhooks, entitlements, featured listings.
- `/admin` pages for moderation, reports, users, plans.
- Contract paths: `/admin/reports`, `/admin/users`, `/reports`, `/plans`, `/me/subscription`, `/subscriptions/checkout`, `/payments/webhook/{gateway}`.

### 8. Mobile application: 🔴
Remaining (all)
- Expo + Expo Router scaffold (folder holds only `mobile/CLAUDE.md`).
- Secure token storage, generated API types.
- Buyer: browse/search/details/enquire/shortlist. Owner: post property with camera. Broker: leads, follow-ups, visits. Push notifications.
- EAS builds, Play Store internal testing.

### 9. Production deployment: 🔴
Done
- `infra/docker-compose.local.yml` (local MySQL).

Remaining
- Production Compose, Nginx (TLS, compression, caching, rate limits, security headers), Let's Encrypt.
- Backups with tested restore; monitoring and alerts; deploy script.
- Security pass (OWASP, dependency scan); DPDP privacy policy and deletion workflow.
- `docs/runbook.md`; production live for Lucknow and Balrampur.

## 4. New scope: REQ-001 Service providers: ⚪
Architects, civil engineers, building material suppliers, advocates (registry), plumbers, electricians, contractors, labour. Recorded in `docs/requirements.md` with a proposed `provider` module. **Blocked** on 10 product-owner questions (onboarding/verification, business model, user journey, contact flow, provider tools, profile fields, supplier catalogue, labour model, reviews, roadmap priority).

## 5. Decisions needed from the product owner
1. Answered 2026-12-04: listing review, broker verification, owner free limit, live edits, 90-day validity, renew → review, area units, no self-moderation, reinstate (REQ-002 rules 1–9); Spring Boot 4 (ADR-013). Answered 2026-12-05: CRM access, manual leads, stage rules (REQ-003); notification channels and reminders (REQ-004). Decided 2026-12-05 (delegated to the orchestrator): owner and broker plans (REQ-005; prices admin-editable, launch offer 3 months Pro free). Payment gateway decided 2026-12-06: Razorpay; no GST yet (not registered); broker plans prepaid, no auto-renew. Still open: Hindi UI, REQ-001.
2. Docs vs code to confirm: ADR-002 (doc proposes Spring Modulith; code uses ArchUnit), ADR-006 (OTP + JWT built; doc still "proposed"). Open: ADR-008 (SEO). ADR-011 decided 2026-12-06: Razorpay (merchant account to open).
3. Where REQ-001 fits in the roadmap.
4. Answered 2026-12-04: bigha/biswa sizes (1 bigha = 20 biswa, 1 biswa = 437 sq ft).
5. Add the PropertyHub blueprint to the repo (e.g. `docs/blueprint.md`) so agents can read it; today it exists only outside the repo.

## 6. Recommended next steps
1. Open and merge the `feature/payments-web` PR to `main` (user): T-027c web checkout + T-031 simulated payment/lock retry, both QA PASS and review APPROVE.
2. T-032 payments follow-ups (next): `paymentStatus` in confirm/simulate responses (also lets the confirm poll detect a settled boost), featured allowance left in Subscription, `featuredUntil` on PropertySummary, Renew after a plan has ended.
3. Before live payments: Razorpay merchant account and keys in `infra/.env` (user); MSG91 sender id and DLT templates registered as PropertyHub4U.
4. REQ-005 r5 pause-on-lapse, operating-cities limit, queued-SMS stop after a downgrade (backend slice).
5. Finish milestone 6: MISSED follow-up job, lead id in FOLLOW_UP/SITE_VISIT notification targets.
6. T-021 contract additions; T-019 contact reveal (needs product-owner rules: who can reveal, daily limit).
7. Add `MYSQL_USER`, `MYSQL_PASSWORD`, `MYSQL_ROOT_PASSWORD` to `infra/.env` (user) so `docker compose up` works (see `docs/run-locally.md`).
8. Review the provisional amenity list; check the first GitHub Actions run.

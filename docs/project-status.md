# PropertyHub — Project Status

**As of:** 2026-12-04 · **Source of truth for milestones:** `docs/development-roadmap.md` · **Requirements:** `docs/requirements.md`

Legend: ✅ Done · 🟡 Partly done · 🔴 Not started · ⚪ Blocked on a decision

## 1. Summary

| # | Milestone | Status | Approx. completion |
|---|---|---|---|
| 1 | Environment and project initialization | 🟡 | 90% |
| 2 | Architecture and database design | 🟡 | 85% |
| 3 | Backend foundation | 🟡 | 85% |
| 4 | Property APIs | 🟡 | 45% (schema, photo upload, listing CRUD + lifecycle) |
| 5 | Web frontend | 🟡 | 65% (on mock API) |
| 6 | Broker CRM | 🔴 | 0% |
| 7 | Admin and subscriptions | 🟡 | 10% (admin cities only) |
| 8 | Mobile application | 🔴 | 0% |
| 9 | Production deployment | 🔴 | 5% (local compose only) |
| — | REQ-001 Service providers marketplace | ⚪ | Requirements recorded; 10 open questions |

**Overall:** foundation is in place (auth, locations, web shell). The core marketplace workflow (**Listing → Moderation → Search → Enquiry → Broker CRM → Follow-up → Site Visit**) is **not yet backed by a real API**: the web pages for listings, search and enquiries run on the MSW mock API only. API coverage: **13 of ~45** contract paths implemented in the backend.

Percentages are estimates by scope, not effort.

## 2. Test status (2026-12-04)

| Suite | Result | Notes |
|---|---|---|
| Frontend unit/component (Vitest) | ✅ 37 / 37 passed | 9 test files |
| Frontend lint (oxlint) | ✅ Clean | |
| Frontend build (tsc + Vite) | ✅ Builds | |
| Backend (`mvnw verify`) | ✅ 314 run, 0 failed, 0 skipped | Spring Boot 4.2.0; run with Colima (Testcontainers MySQL), 2026-12-04 (earlier "121" was an undercount by the counting script); migrations through `V202612041710` apply cleanly |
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
- `docs/requirements.md` (REQ-001 service providers).

Remaining
- Product-owner answers to `architecture.md` §6 (moderation policy, broker verification, owner free-listing limits and broker plans, payment gateway, Hindi UI, REQ-001).
- Decisions on ADR-002 (boundary enforcement), ADR-006 (auth), ADR-008 (SEO), ADR-011 (payments). ADR-013 decided 2026-12-04: Spring Boot 4.
- Design flows/screens for CRM, admin, post-property, mobile.

### 3. Backend foundation: 🟡
Done
- Spring Boot app `com.propertyhub`, modules `shared`, `identity`, `location`. **Upgraded to Spring Boot 4.2.0** (2026-12-04, T-006): springdoc 3.2.1, Testcontainers 2, Jackson 3 (`spring.jackson.use-jackson2-defaults: true` keeps JSON output identical), Spring Security 7; no API or schema change.
- `shared`: Problem Details error handling, request-ID filter, BaseEntity + JPA auditing, paging, Clock, OpenAPI, security config, in-memory rate limiter.
- `identity`: phone OTP request/verify (MSG91 sender), JWT access + refresh rotation, logout, `/me` (get/update), broker profile, auth rate limits.
- `location`: public cities and localities; admin enable/disable for cities and localities.
- Flyway: `V202612031000__location_init`, `V202612031010__identity_init`, `R__location_seed` (Lucknow, Balrampur).
- Local MySQL via `infra/docker-compose.local.yml`.

Implemented endpoints (13)
- `POST /auth/otp/request`, `/auth/otp/verify`, `/auth/refresh`, `/auth/logout`
- `GET /me`, `PATCH /me`, `PUT /me/broker-profile`
- `GET /cities`, `GET /cities/{citySlug}/localities`
- `GET /admin/cities`, `PATCH /admin/cities/{citySlug}`, `GET /admin/cities/{citySlug}/localities`, `PATCH /admin/cities/{citySlug}/localities/{localitySlug}`

Remaining
- `POST /auth/login` (password login) from the contract.
- Boundary/architecture test (ADR-002 undecided).
- Coverage report (exit criterion ≥ 80% on identity application services) not measured.
- Check the first CI run on GitHub.

### 4. Property APIs: 🟡
Done
- Schema (2026-12-04): `media_assets` (`V202612041700__media_init`), `properties`, `property_media`, `amenities`, `property_amenities`, `shortlists` (`V202612041710__listing_init`), verified on MySQL 8 via Testcontainers.

- Amenities: provisional starter list of 31 seeded (`R__listing_amenity_seed.sql`); product owner will add more later.
- `media` module (2026-12-04): `POST /api/v1/media` (JPEG/PNG/WebP ≤ 10 MB, EXIF orientation applied, metadata stripped, JPEG variants 320/640/1280 px, duplicate uploads reused), `StoragePort` + local disk storage, `MediaApi` for other modules; `IdentityApi` (user lookup facade). TwelveMonkeys ImageIO added (approved). 28 new tests.

- `listing` module part 1 (2026-12-04, T-004, in QA/review): POST /properties, GET/PUT/DELETE /properties/{id}, submit (→ PENDING_REVIEW), status (pause/resume/sold/rented), PUT photos (own assets only, ≤30, one cover), amenities by applicable type, GET /me/properties; REQ-002 rules (broker must be VERIFIED, owner 1 free active listing via `app.listing.owner-free-active-limit`, non-price edits of live listings re-reviewed); area normalisation; migration `V202612042000__listing_widen_address_line`. Contract: additive error responses, pincode pattern tightened.
- QA of media (T-005): PASS, 70 edge-case tests added. Review: changes requested → T-015.

Known gaps (listing)
- BIGHA/BISWA rejected until per-city conversion factors are supplied (`cities.bigha_in_sqft`, `biswa_in_sqft`).
- Optimistic-lock conflicts return 500 instead of 409 (T-015). Moderation approve/reject, publish/expiry dates: T-008. Search, contact, shortlist, /amenities: T-009.

Known gaps (media)
- Prod Nginx: `client_max_body_size` ≥ 11m and a `/media/` location on the storage volume (milestone 9 / staging).
- No orphaned-upload cleanup job yet; two identical uploads at the same instant can both be stored (no unique index).

Remaining
- `listing` module: property CRUD, lifecycle (draft → submitted → live → expired/suspended), amenities, shortlist, contact reveal.
- Search: filters, sorting, FULLTEXT, pagination, area-unit normalization (bigha/biswa).
- Expiry job, sitemap endpoint, `EntitlementApi` stub.
- Staging deployment on the Hostinger VPS.
- Contract paths: `/properties*`, `/media`, `/amenities`, `/me/properties`, `/me/shortlist*`, `/properties/{id}/contact`.

### 5. Web frontend: 🟡
Done (working against the mock API)
- Vite + React + TS + Tailwind, TanStack Query, generated API types, MSW mocks.
- Layout with header and mobile bottom navigation; OTP login; route guards by role.
- Home: sliding hero photo banner (6 photos), city picker, locality search, property-type photo tiles, popular localities, post-property call to action.
- Search with filters sheet; property cards; property details with gallery and Call / WhatsApp / Enquire actions; enquiry sheet.
- Post-property 6-step wizard with photos step; My listings; Account.
- Admin: Cities & localities (enable/disable).

Remaining
- Switch from mock API to real backend (blocked on milestone 4).
- Saved properties / shortlist page (currently "Coming soon").
- Owner enquiry inbox (received/sent enquiries).
- City and locality landing pages (SEO).
- SEO per ADR-008 (undecided); analytics hook.
- Playwright flows (search → details → enquiry; login; post property).
- Lighthouse targets (mobile performance ≥ 85, accessibility ≥ 95) not measured.
- Frontend CI workflow.

Known issues
- Home locality search placeholder says "e.g. Gomti Nagar" even when Balrampur is selected (hardcoded Lucknow example; violates the "cities are data" rule).
- Hero photos add about 1.9 MB; consider responsive sizes for phones.
- Hero/tile photos are generic stock (Unsplash), not Lucknow/Balrampur.

### 6. Broker CRM: 🔴
Remaining (all)
- `crm` module: enquiry → lead upsert, pipeline stages, activities, follow-ups, site visits, dashboard.
- `notification` module: outbox, SMS/email adapters, follow-up reminders, new-enquiry alerts.
- `/crm` web area.
- Contract paths: `/properties/{id}/enquiries`, `/me/enquiries/*`, `/crm/*`.

### 7. Admin and subscriptions: 🟡
Done
- Admin cities & localities (backend + web).

Remaining
- `moderation`: review queue, approve/reject/suspend with reasons, abuse reports, broker verification, audit log.
- `subscription`: plans, checkout, payment gateway adapter, signed webhooks, entitlements, featured listings.
- `/admin` pages for moderation, reports, users, plans.
- Contract paths: `/admin/moderation/*`, `/admin/brokers/*`, `/admin/reports`, `/admin/users`, `/reports`, `/plans`, `/me/subscription`, `/subscriptions/checkout`, `/payments/webhook/{gateway}`.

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
1. Answered 2026-12-04: listing review, broker verification, owner free limit (REQ-002), Spring Boot 4 (ADR-013). Still open: broker/owner plan contents, payment gateway, Hindi UI, REQ-001.
2. Docs vs code to confirm: ADR-002 (doc proposes Spring Modulith; code uses ArchUnit), ADR-006 (OTP + JWT built; doc still "proposed"). Open: ADR-008 (SEO), ADR-011 (payments).
3. Where REQ-001 fits in the roadmap.
4. Bigha and biswa conversion factors (sq ft) for Lucknow and Balrampur, so listings can use those units.
5. Add the PropertyHub blueprint to the repo (e.g. `docs/blueprint.md`) so agents can read it; today it exists only outside the repo.

## 6. Recommended next steps
0. Restart Claude Code in this folder so the session starts as the `orchestrator`; then run T-005 (QA + review of the media slice) before T-004.
1. Review and extend the provisional amenity list in `R__listing_amenity_seed.sql`.
2. Check the first GitHub Actions run.
3. Milestone 4: Property APIs (`media`, `listing`, search) and switch the web app from mocks to the real API.
4. Fix the hardcoded locality placeholder on the home page.

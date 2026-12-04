# PropertyHub — Development Roadmap

Status: **Draft v0.1 — awaiting approval** · Each milestone ends with a demo and explicit approval before the next starts.

| # | Milestone | Status |
|---|---|---|
| 1 | Environment and project initialization | 🟡 In progress (toolchain gaps: see below) |
| 2 | Architecture and database design | 🟡 Drafted, awaiting approval |
| 3 | Backend foundation | ⚪ Not started |
| 4 | Property APIs | ⚪ |
| 5 | Web frontend | ⚪ |
| 6 | Broker CRM | ⚪ |
| 7 | Admin and subscriptions | ⚪ |
| 8 | Mobile application | ⚪ |
| 9 | Production deployment | ⚪ (staging VPS set up earlier, during milestone 4) |

---

## 1. Environment and project initialization
**Scope:** toolchain, repo, Claude Code config.
- Install JDK 25 (LTS), Docker, a recent Node LTS; Maven wrapper comes with the backend scaffold.
- `git init`, `.gitignore`, `.editorconfig`, root and per-app `CLAUDE.md`.
- **Exit:** JDK 25 registered in `~/.m2/toolchains.xml` (machine default JDK may differ), `docker compose version` works, `node -v` meets Vite's minimum, first commit made.

## 2. Architecture and database design
**Scope:** `docs/architecture.md`, `docs/database-design.md`, `docs/api-contract.yaml`, this roadmap.
- **Exit:** open questions in architecture.md §6 answered; ADR-002, -006, -008, -011, -013 decided.

## 3. Backend foundation
**Scope:** runnable skeleton with auth. No property features yet.
- Spring Boot project (`com.propertyhub`), Maven wrapper, module packages, boundary test.
- `infra/docker-compose.local.yml` with MySQL 8; Flyway baseline; Testcontainers.
- `shared`: Problem Details errors, request-ID logging, BaseEntity, paging, Clock, OpenAPI UI (local only).
- `identity`: users, roles, OTP (fake SMS sender locally), JWT + refresh rotation, `/me`, broker profile.
- `location`: cities, localities + seed data for Lucknow and Balrampur.
- Rate limiting on auth endpoints. CI (GitHub Actions: `./mvnw verify`).
- **Exit:** login by OTP end-to-end via HTTP; tests for token rotation/reuse detection and authz; ≥ 80% coverage on identity application services.

## 4. Property APIs
**Scope:** `media`, `listing`.
- Image upload → validation → resize variants → storage port (local volume).
- Listing CRUD, lifecycle state machine, amenities, shortlist, contact reveal.
- Search with filters, sorting, FULLTEXT, pagination; area normalization (bigha/biswa per city).
- Expiry scheduled job. Sitemap endpoint.
- Plan-quota check stubbed via `EntitlementApi` (always allow) until milestone 7.
- Staging deployment on the VPS (Compose + Nginx + TLS) so later milestones are tested in a production-like setup.
- **Exit:** search p95 < 300 ms on 50k synthetic listings; lifecycle transitions fully tested.

## 5. Web frontend
**Scope:** public marketplace + account.
- Vite + React + TS + Tailwind scaffold; generated API types; auth (OTP) flow; layouts; design primitives.
- Home (city picker), city/locality landing pages, search with filters, property details with gallery, enquiry form, shortlist, post-property wizard, my listings, owner enquiry inbox.
- SEO per ADR-008; analytics hook.
- Admin location management (pulled forward from milestone 7): `/admin/cities` page, ADMIN role only, lists all cities and localities and enables/disables them (`is_active`). Adding new cities/localities stays seed-only for now; audit logging comes with the milestone 7 audit log.
- **Exit:** Lighthouse mobile ≥ 85 performance and ≥ 95 accessibility on home/search/details; Playwright flows green.

## 6. Broker CRM
**Scope:** `crm` backend + `/crm` web area.
- Enquiry → lead upsert, pipeline stages, activities, follow-ups, site visits, dashboard.
- Notification module: outbox, SMS/email adapters, follow-up reminder job, new-enquiry alerts.
- **Exit:** a broker can work a lead from enquiry to WON on the web; reminders delivered; duplicate-enquiry rules tested.

## 7. Admin and subscriptions
**Scope:** `moderation`, `subscription`, `/admin` web area.
- Review queue, approve/reject/suspend with reasons, reports, broker verification, audit log.
- Plans, checkout, payment gateway adapter, signature-verified webhooks, entitlements enforced in listing/crm, featured listings.
- **Exit:** paid broker plan purchasable end-to-end in gateway test mode; quota enforcement tested; all admin actions audited.

## 8. Mobile application
**Scope:** Expo app for buyer, owner, broker.
- Expo Router scaffold, secure token storage, generated API types.
- Browse/search/details/enquire/shortlist; post property with camera; broker leads, follow-ups, visits; push notifications (Expo).
- EAS builds; Play Store internal testing track first.
- **Exit:** internal testers complete core flows on a low-end Android device on 4G.

## 9. Production deployment
**Scope:** harden staging into production.
- Production Compose, Nginx (TLS, gzip/brotli, caching, rate limits, security headers), Let's Encrypt auto-renew.
- Backups: nightly DB dump + media sync off-site, 14-day retention, **tested restore**.
- Monitoring: Actuator health, uptime checks, log rotation, disk/CPU alerts, error tracking.
- Zero-downtime-ish deploy script (pull image → migrate → health-check → switch).
- Security pass (OWASP checklist, dependency scan), DPDP privacy policy and deletion workflow.
- **Exit:** production live for Lucknow and Balrampur; runbook in `docs/runbook.md`.

---

## Definition of done (every task)
- Contract (`api-contract.yaml`) and DB doc updated in the same change.
- Unit + integration tests pass; lint/format clean; boundary test green.
- No secrets committed; new config documented in `.env.example`.
- Reviewed against the module rules in `backend/CLAUDE.md`.

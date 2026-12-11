# PropertyHub — Architecture

Status: **Draft v0.1 — awaiting approval** · Last updated 2026-12-03

## 1. Context

PropertyHub is a multi-city real estate marketplace with a built-in broker CRM. Launch markets are Lucknow (metro, apartments/builder floors/plots) and Balrampur (small town, independent houses, plots, agricultural land measured in bigha/biswa).

| Actor | Main jobs |
|---|---|
| Visitor / Buyer / Tenant | Search by city & locality, view details, shortlist, enquire, call/WhatsApp |
| Owner | Post and manage own listings, respond to enquiries |
| Broker | Post listings at volume, manage leads, follow-ups, site visits; pays for a plan |
| Moderator / Admin | Approve listings, handle reports, verify brokers, manage plans, cities, localities |

External systems: SMS/OTP provider, email provider, WhatsApp Business API (later), payment gateway, push notifications (Expo), maps/geocoding.

## 2. System overview

```
                 ┌──────────────────── Hostinger VPS (Docker Compose) ───────────────────┐
 Browser ──HTTPS─┤ Nginx ─┬─ /            → static SPA (frontend build)                   │
 Mobile app ─────┤  (TLS) ├─ /api/        → backend:8080 (Spring Boot, single JAR)         │
                 │        └─ /media/      → media volume (read-only, cached)               │
                 │                              │                                         │
                 │                         MySQL 8 (volume)   media volume   backups → off-site
                 └────────────────────────────────────────────────────────────────────────┘
                                   │ outbound: SMS · email · payment gateway · Expo push
```

## 3. Backend: modular monolith

One Spring Boot application, split into modules with explicit public APIs. Each module owns its tables, and modules don't share entities. This keeps one simple deployment and gives clean seams for extracting a module later if it ever needs to be.

### 3.1 Modules

| Module | Responsibility | Owns tables (prefix) |
|---|---|---|
| `shared` | Kernel: security plumbing, error model, base entity, paging, events infra. No business logic. | `audit_log` |
| `identity` | Users, roles, phone OTP, password login, JWT/refresh tokens, profiles, broker profile & RERA details | `users`, `user_roles`, `otp_challenges`, `refresh_tokens`, `broker_profiles` |
| `location` | States, cities, localities, area-unit conversions per city | `states`, `cities`, `localities` |
| `media` | Upload, validation, resizing, storage abstraction, public URLs | `media_assets` |
| `listing` | Properties, attributes, amenities, media links, lifecycle, shortlists, search | `properties`, `property_media`, `amenities`, `property_amenities`, `shortlists` |
| `crm` | Enquiries → leads, pipeline, activities, follow-ups, site visits | `enquiries`, `leads`, `lead_activities`, `follow_ups`, `site_visits` |
| `subscription` | Plans, subscriptions, payments, entitlements (quotas) | `plans`, `subscriptions`, `payments`, `payment_webhook_events`, `featured_uses` |
| `moderation` | Listing review decisions, abuse reports, broker verification decisions | `moderation_actions`, `reports` |
| `notification` | Outbox, templates, channel senders (SMS, email, WhatsApp, push), device tokens | `notifications`, `device_tokens` |
| `provider` *(proposed, REQ-001)* | Home & construction service providers (architects, civil engineers, material suppliers, advocates, plumbers, electricians, contractors, labour): categories, profiles, cities served | `provider_categories`, `provider_profiles`, `provider_cities`, `provider_media` (tentative) |

### 3.2 Dependency graph (allowed direction of synchronous calls)

```
                 ┌──────────── shared (everyone depends on it; it depends on nothing) ────────────┐
identity ◄────────────── listing ◄──────── crm
location ◄──────────────┘  │  ▲             │
media ◄────────────────────┘  │             │
subscription ◄────────────────┘ (quota check)◄┘ (CRM feature check)
moderation ──► listing, identity  (calls their api to apply decisions)
notification ── listens to events from all modules; nobody calls it synchronously except via events
```

Rules: no cycles. When a lower module needs to react to a higher one (e.g. listing reacting to a moderation decision), the higher one **calls the lower one's api** or **publishes an event**; the lower one never imports the higher one.

### 3.3 Module communication

- **Synchronous queries/commands** → the other module's `api` facade (plain Java interface, DTO records).
- **Side effects** → domain events published in the transaction and handled `AFTER_COMMIT` (e.g. `EnquiryCreated` → notification sends SMS to poster; `ListingApproved` → notification to poster).
- Event delivery must survive crashes: an event publication registry / outbox table (ADR-010).

### 3.4 Key domain flows

**Listing lifecycle**

```
DRAFT ──submit──► PENDING_REVIEW ──approve──► ACTIVE ──► SOLD | RENTED | EXPIRED (auto after N days)
  ▲                    │ reject                 │  ▲
  └──── edit ◄── REJECTED                    PAUSED (by poster)
ACTIVE/PAUSED ──moderator──► SUSPENDED      any ──poster──► DELETED (soft)
```
Editing material fields of an ACTIVE listing sends it back to PENDING_REVIEW (policy to confirm).

**Enquiry → lead**

1. Buyer submits enquiry on a listing (logged in, or phone-verified via OTP).
2. `crm` creates an `enquiry` and upserts a `lead` for (poster, buyer phone): repeated enquiries from the same buyer join one lead.
3. `EnquiryCreated` event → notification to the poster (SMS/push), confirmation to the buyer.
4. Brokers work the lead through the pipeline: `NEW → CONTACTED → SITE_VISIT_SCHEDULED → NEGOTIATION → WON | LOST`.
   Owners see a simple enquiry inbox. Brokers get the full CRM, depending on their plan.

**Subscription & entitlements**

`subscription.api.EntitlementApi` answers questions like "can user X publish another listing?" and "does broker X have CRM access?". `listing` and `crm` check it before acting. Payments go through a gateway port. A subscription is activated only after a server-side verified payment webhook.

## 4. Cross-cutting decisions

### ADR-001 Modular monolith (accepted)
One deployable; modules as packages with enforced boundaries. Microservices would cost more to operate on one VPS with a small team. **Consequence:** we need boundary tests (ADR-002) and the discipline of having no cross-module joins.

### ADR-002 Boundary enforcement (proposed)
Use **Spring Modulith** (verification test + JPA event publication registry, which gives us the outbox). Alternative: ArchUnit plus a hand-written outbox. Recommendation: Spring Modulith, since it does both jobs with one well-supported dependency.

### ADR-003 Multi-city = data partition, not multi-tenancy (accepted)
One schema. Listings and localities carry `city_id`, and search is always scoped by city. Adding a city is a data change: insert the city and its localities, with no deploy. City-specific settings (bigha size, listing expiry days, enabled flag) live in `cities`.

### ADR-004 Identifiers (accepted)
`BIGINT AUTO_INCREMENT` primary keys internally (fast InnoDB clustering). Every externally visible entity also has `public_id CHAR(26)` (ULID), and only this goes into APIs and URLs. That prevents enumeration and scraping by sequential ID.

### ADR-005 Contract-first REST API (accepted)
`docs/api-contract.yaml` (OpenAPI 3.1) is the source of truth. Base path `/api/v1`. JSON camelCase. Errors as RFC 9457 Problem Details with a stable `code`. Offset pagination (`page`, `size` ≤ 50) returning `{items, page, size, totalItems, totalPages}`. Web and mobile generate TypeScript types from the contract.

### ADR-006 Authentication (proposed)
- Primary: **phone + OTP**. Secondary: email/phone + password for brokers and admins who want it.
- Access token: JWT (HS256 or EdDSA), 15 min, sent in the `Authorization` header. Never stored in localStorage.
- Refresh token: opaque random value, stored hashed, rotated on every use. If a token that was already used shows up again, the whole token family is revoked.
  - Web: delivered as an `HttpOnly; Secure; SameSite=Strict; Path=/api/v1/auth` cookie.
  - Mobile: returned in the response body and stored in `expo-secure-store`.
- Admin/moderator accounts: password + OTP (2-step) required.

### ADR-007 Search in MySQL first (accepted)
Structured filters (city, locality, type, transaction, price, bedrooms, area) on composite indexes, plus InnoDB FULLTEXT on title/description. All of this sits behind a `PropertySearchPort` inside `listing`. Move to OpenSearch/Meilisearch only when data volume or relevance needs prove it.

### ADR-008 SEO for the public site (open: needs decision)
A Vite SPA is weak for SEO, and organic search is the main acquisition channel for property portals. Options:
1. **SPA + prerendering** of public routes (city, locality, property pages) with per-route meta. This keeps the stack as specified. *(recommended for launch)*
2. Later, move the public marketplace to an SSR framework while keeping the CRM/admin as SPA.
Either way: server-generated `sitemap.xml` from the backend, canonical URLs, structured data (`schema.org/RealEstateListing`).

### ADR-009 Media storage (accepted for launch)
`StoragePort` abstraction. Launch: local Docker volume on the VPS, served by Nginx under `/media/` with long cache headers. Images are resized server-side into fixed variants (thumb, card, large). EXIF and GPS metadata are stripped. **Amended 2026-12-04 (product owner approved):** image decoding uses TwelveMonkeys ImageIO (pure Java); accepted inputs are JPEG, PNG and WebP; variants are stored as **JPEG only** (WebP output deferred); HEIC is rejected for now (iOS browsers convert HEIC to JPEG on upload, and the mobile app resizes to JPEG on device). Only the variants are stored, never the original upload. Migrate to S3-compatible object storage when disk or bandwidth demands it, which needs no code change outside `media`.
**Amended 2026-12-10 (product owner):** production images move to **Cloudflare R2** through a new `StoragePort` adapter; the product owner approved the dependency **AWS SDK for Java v2 `s3`** (R2 is S3-compatible; the official client is safer than a hand-written signer). Local and test keep the filesystem adapter. Images are served from a public media hostname on the R2 bucket (custom domain via Cloudflare), so the web CSP `img-src` gets that origin. Task T-034.

### ADR-010 Events and notifications (accepted)
Domain events go through an outbox/publication registry, so a crash between commit and handling does not lose notifications. `notification` renders templates and sends through channel adapters (SMS provider, SMTP/transactional email, Expo push; WhatsApp later). All senders sit behind interfaces with a logging fake in `local`/`test`.

### ADR-011 Payments (accepted)
`PaymentGatewayPort` with an Indian gateway adapter (Razorpay suggested: UPI, cards, netbanking, webhooks). Amounts in paise. Subscription activation is idempotent and driven by verified webhooks. Exact provider: **open question**.
**Amended 2026-12-06 (user):** provider = **Razorpay** (Orders API + Checkout on the web, signature-verified webhooks; test mode until the merchant account is approved). Called over its REST API through `PaymentGatewayPort` with the existing HTTP client, so no new SDK dependency; keys (`RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET`, `RAZORPAY_WEBHOOK_SECRET`) only in the environment. The business opens the merchant account (PAN, bank, KYC). Revisit if fees or UPI success rates disappoint.

### ADR-012 Deployment (accepted)
Single Hostinger VPS with Docker Compose services `nginx`, `backend`, `mysql`. The frontend is built into static files that Nginx serves. TLS via Let's Encrypt (certbot). Nightly `mysqldump` plus media sync to off-site storage, and a restore drill each milestone. Containers log to stdout with rotated json-file logs. Spring Actuator health is exposed only internally. Uptime monitoring is external.
**Amended 2026-12-10 (product owner, orchestrator):** cheapest safe start: one Hostinger KVM 1 (4 GB, Ubuntu 24.04), upgradeable in place to KVM 2. The same VPS first runs a private **staging** site (Spring profile `staging`: prod settings + Nginx basic auth on the whole site + a fixed OTP code from the server `.env` + Razorpay test keys), then becomes production (profile `prod`: refuses to start without MSG91 and Razorpay keys, never accepts a fixed OTP). Memory caps: JVM heap ~1 GB, MySQL buffer pool ~512 MB. Only ports 22 (SSH keys only), 80, 443 open; MySQL not published. Backend image built on the VPS from the repo (no registry). Free uptime monitoring (UptimeRobot); off-site backups = weekly download to the owner's machine until a storage bucket is chosen.
**Amended again 2026-12-10 (product owner's hosting plan):** web app on **Cloudflare Pages** (static build; headers/CSP in `_headers`, SPA fallback in `_redirects`); DNS and TLS on **Cloudflare** (proxied; VPS Nginx uses a Cloudflare Origin CA certificate, no Let's Encrypt); VPS (4 GB, ₹500–800/month) runs only Nginx (API at `api.<domain>`), backend and MySQL; staging protected by **Cloudflare Access** instead of Nginx basic auth (basic auth would clash with Bearer tokens); images move to **Cloudflare R2** (ADR-007 StoragePort adapter, task T-034); backups uploaded off-site with rclone to a **private R2 bucket** (product owner, 2026-12-10; free tier 10 GB, separate from the public media bucket); existing domain. **Firebase push notifications** are planned (₹0) but not in scope yet: they need a requirement entry and come with the mobile app (milestone 8) or web push later.
**Amended 2026-12-11 (product owner): no-card start.** R2 needs a payment card, so launch uses only services that don't: Cloudflare free (DNS, proxy, TLS, Access) and Cloudflare Pages for the web app; **listing photos on the VPS disk** (`MEDIA_STORAGE=local`, served by Nginx at `api.<domain>/media`, included in the nightly backup); **off-site backups to Google Drive** (15 GB free) through rclone with a **crypt** remote (encrypted names and contents; password + salt kept by the owner outside the server) and the `drive.file` scope limited to one folder. The live MySQL database always stays on the VPS; Drive holds only encrypted backup copies. The R2 adapter (ADR-009, T-034) stays built and is switched on later by configuration when photo traffic grows or a card is acceptable.

### ADR-013 Framework versions (accepted)
The brief specifies **Spring Boot 3**. Spring Boot 4 has been released, and open-source support for the 3.x line is ending or has ended. Before scaffolding we should choose between: (a) latest Spring Boot 3.5.x as specified, accepting a planned upgrade later, or (b) Spring Boot 4.x now. Recommendation: (b) for a greenfield project, but it is your call. **Decided 2026-12-04 by the product owner: (b) upgrade to Spring Boot 4 now** (code was on 3.5.16; upgrade task T-006). **Java: decided 2026-12-03, Java 25 LTS** (replacing 21, which the brief specified). Either Spring Boot option runs on it.

## 5. Non-functional targets (launch)

| Area | Target |
|---|---|
| Search API p95 | < 300 ms at 50k listings |
| Availability | 99.5% (single VPS, documented restore < 2 h) |
| Backups | Daily DB + media, 14-day retention, off-site |
| Security | OWASP ASVS L1 basics, rate limits on OTP/login/enquiry, audit log for admin actions |
| Privacy | Buyer phone shown to poster only after enquiry; poster phone revealed only to logged-in users (rate-limited) to deter scraping; DPDP Act 2023 alignment (consent, deletion requests) |
| Mobile networks | Search result payload < 50 KB per page, images lazy-loaded |

## 6. Open questions for product owner

1. ~~Do all new listings need manual approval?~~ **Decided 2026-12-04: all listings are reviewed** (REQ-002).
2. ~~Is broker verification mandatory before posting?~~ **Decided 2026-12-04: yes** (REQ-002).
3. ~~Can owners post for free?~~ **Decided 2026-12-04: 1 free active listing** (REQ-002). Plans decided 2026-12-05: REQ-005 (prices and limits stored as admin-editable data in `subscription`).
4. Payment gateway preference (existing accounts?). SMS provider decided: **MSG91** (Flow API, DLT-approved OTP template; `Msg91OtpSender` in `identity`, to move behind `notification` when that module lands).
5. Hindi UI at launch or later?
6. ADR-008 (SEO approach). ADR-013 decided 2026-12-04 (Spring Boot 4).
7. Service providers marketplace (REQ-001): onboarding, business model, user journey and priority. See the open questions in `docs/requirements.md`.

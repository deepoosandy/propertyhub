# Backend — PropertyHub API

Java 25 (LTS) · Spring Boot 4.x · Spring Security 7 · Spring Data JPA (Hibernate 7) · Jackson 3 (`tools.jackson.*`) · MySQL 8 · Flyway · Maven (wrapper `./mvnw`).
Architecture: **modular monolith** — one deployable JAR, strict internal module boundaries. See `../docs/architecture.md`.

## Package layout

```
com.propertyhub
├── PropertyHubApplication.java
├── shared/                  # kernel: no business logic
│   ├── config/              # Jackson, clock, CORS, OpenAPI
│   ├── security/            # JWT filter, CurrentUser, method-security helpers
│   ├── web/                 # ProblemDetail handler, PageResponse, request-id filter
│   ├── persistence/         # BaseEntity (id, publicId, timestamps, version), converters
│   ├── events/              # DomainEvent marker, outbox helpers
│   └── util/
├── identity/                # users, roles, OTP, tokens, broker profiles & verification
├── location/                # states, cities, localities
├── media/                   # file storage abstraction, image processing
├── listing/                 # properties, media links, amenities, shortlists, search
├── crm/                     # enquiries, leads, activities, follow-ups, site visits
├── subscription/            # plans, subscriptions, payments, entitlements
├── moderation/              # listing review queue, reports, broker verification decisions
└── notification/            # outbox, templates, SMS/email/WhatsApp/push senders
```

Inside every module:

```
<module>/
├── api/          # PUBLIC: facade interface(s) (e.g. ListingApi), DTO records, domain events
├── domain/       # entities, value objects, enums, repositories (package-private where possible)
├── application/  # use-case services (transaction boundaries live here)
└── web/          # @RestController, request/response records, mappers
```

## Module boundary rules (enforced by `ModuleBoundaryTest`, ArchUnit)

1. A module may import only **its own packages**, `shared`, and **other modules' `api` packages**.
2. **No JPA relationships across modules.** Reference other modules' data by ID (`Long cityId`), never `@ManyToOne City`.
3. Each module owns its tables (see `docs/database-design.md`). Never query another module's tables, not even with native SQL.
4. Synchronous cross-module calls go through the `api` facade. Side effects (notifications, counters, audit) go through **domain events** (`ApplicationEventPublisher` + `@TransactionalEventListener(AFTER_COMMIT)`).
5. Dependency graph must stay acyclic (see architecture.md). If you need a cycle, use an event instead.
6. `shared` must never import from a business module.

## JDK selection (Java 25 for the backend only)

The machine default JDK may be newer (e.g. 27). The backend must always compile, test and run on **Java 25**, chosen through **Maven Toolchains**, not through `JAVA_HOME`:
- Each developer machine declares its JDK 25 in `~/.m2/toolchains.xml` (`type=jdk`, `version=25`). That file is machine-specific and stays out of the repo.
- `pom.xml` sets `<java.version>25</java.version>` and `maven-compiler-plugin` `<release>25</release>`, and binds `maven-toolchains-plugin` (`toolchain` goal) requiring `jdk` version `25`. Compiler, Surefire/Failsafe and `spring-boot:run` then use JDK 25 whatever JDK runs Maven itself.
- A build with no JDK 25 toolchain must fail fast. Don't fall back silently.
- Docker images use a Java 25 base image.

## Coding standards

- Java 25: records for DTOs/commands, `sealed` types for results where useful, no Lombok on entities (Lombok allowed only if approved — default: none).
- Constructor injection only; no field `@Autowired`.
- Controllers are thin: validate (`jakarta.validation`) → call application service → map to response. No repositories in controllers.
- Transactions: `@Transactional` on application services only. Read methods `readOnly = true`.
- Entities never leave the module — map to DTOs in `api`/`web`.
- Errors: throw typed exceptions (`NotFoundException`, `ConflictException`, `ForbiddenException`, `BusinessRuleException`) → global handler returns **RFC 9457 Problem Details** with a stable `code`.
- IDs: internal `BIGINT` PK; APIs expose `publicId` (ULID string). Never expose internal IDs.
- Validation messages and error codes are stable strings (`LISTING_NOT_FOUND`), clients rely on them.
- Logging: SLF4J, structured key=value; never log OTPs, tokens, passwords, full phone numbers (mask `+91******1234`).
- Time: inject `java.time.Clock`; store `Instant` (UTC). No `LocalDateTime.now()`.
- Money: `long` rupees for listing prices; `long` paise for payments. Never `double`.

## Security

- Stateless JWT: access token 15 min (header `Authorization: Bearer`), refresh token 30 days, rotated on use, stored **hashed** in DB, revocable.
- Roles: `USER` (buyer/owner), `BROKER`, `MODERATOR`, `ADMIN`. Ownership checks in application services (e.g. only the poster edits a listing), not only role checks.
- Passwords (optional login method): BCrypt/Argon2 via `DelegatingPasswordEncoder`.
- OTP: 6 digits, 5 min TTL, max 5 attempts, rate-limited per phone and per IP; stored hashed.
- CORS allow-list from env. Access tokens are never cookies, so CSRF protection is off for the API, except that the web refresh cookie (`SameSite=Strict`, `Path=/api/v1/auth`) is accepted only on the refresh/logout endpoints with an `Origin` check (ADR-006).

## Database & Flyway

- Migrations: `src/main/resources/db/migration/V{yyyyMMddHHmm}__{module}_{description}.sql` (timestamp versions avoid merge collisions).
- Never edit an applied migration; add a new one. `spring.jpa.hibernate.ddl-auto=validate` everywhere.
- Every table: `utf8mb4` / `utf8mb4_0900_ai_ci`, `InnoDB`, columns per `docs/database-design.md` conventions.
- Seed reference data (cities, localities, amenities, plans) via migrations `R__` repeatable scripts only for reference data.

## Testing

- Unit: JUnit 5 + AssertJ + Mockito for application services.
- Integration: `@SpringBootTest` / `@DataJpaTest` against **MySQL via Testcontainers** (not H2 — dialect differences).
- Web: `@WebMvcTest` + Spring Security test for authz rules on every endpoint.
- Architecture test enforcing the boundary rules above (`src/test/java/com/propertyhub/ModuleBoundaryTest.java`): add each new module to it.
- Contract: responses must match `docs/api-contract.yaml`.

## Configuration

- Profiles: `local`, `test`, `staging`, `prod` (server setup: `docs/deploy.md`: API on `api.<domain>` behind Cloudflare, web on Cloudflare Pages; `infra/docker-compose.prod.yml`, image `backend/Dockerfile`; `CORS_ALLOWED_ORIGINS` = the web origins, same-site with the API so the host-only `SameSite=Strict` refresh cookie works, `CrossSubdomainRefreshCookieWebTest`). `staging` = prod settings + fixed OTP `OTP_DEV_CODE` (`DevOtpCodeConfig`, local|staging) + Razorpay test keys; with `MSG91_AUTH_KEY` empty, staging skips OTP/notification SMS (`shared.config.SmsMode`, `StagingOtpSenderConfig`, `StagingSmsSenderConfig`; the OTP code is never logged). `prod` fails fast without MSG91 (`Msg91OtpSender`/`Msg91SmsSender`) and Razorpay keys (`RazorpayGateway`), with `OTP_DEV_CODE` set (`ProdOtpDevCodeCheck`) or a non-absolute `MEDIA_PUBLIC_BASE_URL` (`AbsoluteMediaUrlCheck`, also staging). All secrets via env vars (`DB_URL`, `DB_USER`, `DB_PASSWORD`, `JWT_SECRET`, `MSG91_AUTH_KEY`, `MSG91_OTP_TEMPLATE_ID`, …).
- `application.yml` holds non-secret defaults only.
- Non-secret env settings: `ADMIN_PHONES` (`app.identity.admin-phones`, comma-separated E.164; those users get ADMIN + MODERATOR on OTP login), `LISTING_EXPIRY_CRON` (`app.listing.expiry-job.cron`, default hourly), `LISTING_SHORTLIST_MAX` (`app.listing.shortlist-max`, default 500), `CORS_ALLOWED_ORIGINS`, `MEDIA_*` (`MEDIA_STORAGE` = `app.media.storage`: `local` → `LocalFileStorage` (default in every profile; staging/prod: media volume served by Nginx, `MEDIA_PUBLIC_BASE_URL` = `https://<api-host>/media/`, ADR-012 no-card start), `r2` → `R2Storage` via `R2StorageConfig` (optional later switch; AWS SDK v2 `s3` + `url-connection-client`, path-style, region `auto`, checksums WHEN_REQUIRED; env `R2_ACCOUNT_ID`, `R2_ACCESS_KEY_ID`, `R2_SECRET_ACCESS_KEY`, `R2_MEDIA_BUCKET`, startup fails naming missing vars, secrets redacted in `R2Properties.toString`); DB stores relative keys, URL = `MEDIA_PUBLIC_BASE_URL` + key; S3 test: `R2StorageS3IntegrationTest` on `rclone serve s3` since MinIO images are gone), `DB_LOCK_WAIT_TIMEOUT_SECONDS` (row-lock wait per connection, default 5; lock failures answer 409 `CONCURRENT_UPDATE`). Moderation reason codes: `app.moderation.rejection-reasons`. Plans (REQ-005): `LAUNCH_OFFER_ENDS_AT` (`app.subscription.launch-offer-ends-at`, ISO instant; empty = launch not dated, offer running), `app.subscription.checkout-ttl` (15m: unpaid checkouts cancelled by the lifecycle job), `app.subscription.checkout-rate-limit` (20/h per user); limits and prices live in the `plans` table, never in config. Payments (ADR-011): `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET`, `RAZORPAY_WEBHOOK_SECRET` (`app.payment.razorpay.*`, secrets, never logged; `RazorpayGateway` outside local/test refuses to start without them, `FakePaymentGateway` in local/test, key `rzp_test_fake` unless set; local profile only: `POST /api/v1/dev/payments/{paymentId}/simulate` {outcome SUCCESS|FAILURE} (`DevPaymentController`/`DevPaymentSimulator`, `@Profile("local")`, owner only, same settle path as confirm; 404 elsewhere, tests register it via `DevPaymentTestBeans`); confirm/webhook/simulate rerun the transaction up to 3 times on a lost deadlock or lock wait (`LockRetry`), and the lifecycle job cancels stale checkouts per user under `UserLock`), `app.payment.time-zone` (Asia/Kolkata: featured-allowance month), `app.payment.renewal-reminder-before` (3d), `SUBSCRIPTION_LIFECYCLE_CRON` (`app.payment.lifecycle-job.cron`, every 5 min: expire ended / start scheduled purchases; `-` off), `SUBSCRIPTION_RENEWAL_REMINDER_CRON` (`app.payment.renewal-reminder-job.cron`, hourly; `-` off), templates `PLAN_RENEWAL_DUE` (`MSG91_TEMPLATE_PLAN_RENEWAL_DUE`), `PAYMENT_REFUND_DUE` (in-app). Enquiry repeat window and rate limits: `app.crm.*`; CRM: `CRM_TIME_ZONE` (`app.crm.time-zone`, default Asia/Kolkata: "today", dashboard week, summary), `app.crm.lost-reasons`, `app.crm.new-lead-window` (7d), `app.crm.max-visit-range` (62d), `CRM_DAILY_SUMMARY_CRON` (`app.crm.daily-summary.cron`, default 08:00; `-` off). Notifications (REQ-004): `NOTIFICATION_DISPATCH_CRON` (`app.notification.dispatcher.cron`, default every 15 s; `-` off), `NOTIFICATION_SMS_VARIABLE_MAX_LENGTH` (`app.notification.sms-variable-max-length`, default 30), template catalogue `app.notification.templates.<CODE>` (in-app title/body, `msg91-template-id` from `MSG91_TEMPLATE_<CODE>`).
- Notifications: enqueue through `NotificationApi` inside your transaction (propagation MANDATORY; AFTER_COMMIT listeners use `REQUIRES_NEW`). The dispatcher claims due rows (`FOR UPDATE SKIP LOCKED` + lease `app.notification.dispatcher.lease`), sends outside any transaction, then records each result; at-least-once. `@EnableScheduling` lives only in `shared.config.SchedulingConfig` (pool size 2). Scheduled notifications (follow-up due, 08:00 IST daily summary) are enqueued by the owning module (crm) with `scheduledAt`.

## Commands

```
./mvnw spotless:apply        # format
./mvnw verify                # build + all tests
./mvnw spring-boot:run -Dspring-boot.run.profiles=local
```

Testcontainers tests are skipped when Docker is not running; a skipped suite is **NOT VERIFIED**, never a pass. Docker Desktop is often off on the dev machine; Colima works instead:
`colima start` then `DOCKER_HOST=unix://$HOME/.colima/default/docker.sock TESTCONTAINERS_DOCKER_SOCKET_OVERRIDE=/var/run/docker.sock TESTCONTAINERS_RYUK_DISABLED=true ./mvnw -q verify`.

Implemented modules so far: `shared`, `identity`, `location`, `media`, `listing`, `moderation` (listing queue/decisions, broker verification; reports later), `crm` (enquiries, lead upsert, `/crm/*` pipeline: leads, activities, follow-ups with reminders, site visits, dashboard, 08:00 summary), `subscription` (plans catalogue + admin edit, `EntitlementApi`: CRM = VERIFIED broker, effective plan = running paid PLAN, else OWNER_FREE (+ extra-listing slots) / BROKER_PRO during the launch offer / BROKER_STARTER; listing and lead limits and SMS flags read from it; usage via `UsageCounter` beans in listing/crm; Razorpay checkout/confirm/webhook behind `PaymentGatewayPort`, broker featured allowance, featuring via `FeaturedListingPort` implemented in listing), `notification` (SMS + in-app outbox, REQ-004). Current progress: `docs/project-status.md`.

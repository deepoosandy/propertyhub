# PropertyHub — Database Design

Status: **Draft v0.1 — awaiting approval** · MySQL 8 · InnoDB · `utf8mb4` / `utf8mb4_0900_ai_ci`
Migrations: Flyway, `backend/src/main/resources/db/migration/V{yyyyMMddHHmm}__{module}_{desc}.sql`.

## 1. Conventions

| Rule | Detail |
|---|---|
| Table names | `snake_case`, plural (`properties`) |
| Primary key | `id BIGINT UNSIGNED AUTO_INCREMENT` |
| Public ID | `public_id CHAR(26) NOT NULL UNIQUE` (ULID) on every entity exposed by the API |
| Timestamps | `created_at DATETIME(6) NOT NULL`, `updated_at DATETIME(6) NOT NULL`, stored in UTC |
| Soft delete | `deleted_at DATETIME(6) NULL` on user-generated content (users, properties, leads) |
| Optimistic lock | `version INT NOT NULL DEFAULT 0` on mutable aggregates |
| Enums | `VARCHAR(32)` + `CHECK` constraint (not MySQL `ENUM`, which needs ALTERs to extend) |
| Money | listing prices `BIGINT` whole rupees; payments `BIGINT` paise |
| Area | `area_value DECIMAL(12,2)` + `area_unit` + computed `area_sqft DECIMAL(14,2)` for search |
| Geo | `latitude DECIMAL(9,6)`, `longitude DECIMAL(9,6)`; spatial `POINT SRID 4326` added when map search arrives |
| Foreign keys | Real FKs **within** a module. **Across** modules: store the ID with an index but **no FK constraint**, which keeps modules separable |
| Phone | `VARCHAR(16)` E.164 |
| Secrets | OTP codes, refresh tokens: store SHA-256 hash only |

## 2. Entity-relationship overview

```mermaid
erDiagram
  users ||--o{ user_roles : has
  users ||--o| broker_profiles : "is broker"
  users ||--o{ refresh_tokens : has
  states ||--o{ cities : contains
  cities ||--o{ localities : contains
  users ||--o{ properties : posts
  cities ||--o{ properties : "in"
  localities ||--o{ properties : "in"
  properties ||--o{ property_media : has
  media_assets ||--o{ property_media : "used by"
  properties ||--o{ property_amenities : has
  amenities ||--o{ property_amenities : ""
  users ||--o{ shortlists : saves
  properties ||--o{ shortlists : ""
  properties ||--o{ enquiries : receives
  enquiries }o--|| leads : "grouped into"
  users ||--o{ leads : "owns (poster)"
  leads ||--o{ lead_activities : logs
  leads ||--o{ follow_ups : schedules
  leads ||--o{ site_visits : schedules
  plans ||--o{ subscriptions : ""
  users ||--o{ subscriptions : has
  subscriptions ||--o{ payments : "paid by"
  users ||--o{ featured_uses : "features (broker)"
  properties ||--o{ moderation_actions : ""
  users ||--o{ reports : files
```

## 3. Tables by module

### identity

**users**: `id`, `public_id`, `phone` (UNIQUE, nullable until verified), `phone_verified_at`, `email` (UNIQUE, nullable), `email_verified_at`, `password_hash` (nullable), `full_name`, `avatar_media_id` (→ media, no FK), `preferred_city_id` (→ location, no FK), `preferred_language` (`en`/`hi`), `status` (`ACTIVE`, `BLOCKED`, `DELETED`), `last_login_at`, timestamps, `deleted_at`, `version`, `phone_reversed` (VIRTUAL generated `REVERSE(phone)`, not mapped by JPA). Indexes: `ix_users_preferred_city`, `ix_users_deleted_created` (`deleted_at`, `created_at`; admin user list newest first, soft-deleted rows skipped), `ix_users_phone_reversed` (admin search by the last digits of the phone as a prefix of the reversed phone). Admin name search is a case-insensitive contains match (LIKE with `ESCAPE '!'`) and is not indexed (≤ 100k users); deleted users are excluded.

**user_roles**: `user_id` FK, `role` (`USER`, `BROKER`, `MODERATOR`, `ADMIN`). PK (`user_id`, `role`). Index `ix_user_roles_role` (`role`) for the admin role filter.

**broker_profiles**: `user_id` PK/FK, `agency_name`, `rera_number`, `rera_state` (default `UP`), `office_address`, `operating_city_ids` (JSON array), `years_experience`, `verification_status` (`UNVERIFIED`, `PENDING`, `VERIFIED`, `REJECTED`), `verified_at`, `verification_requested_at` (set only when the profile enters PENDING; later edits keep it), `bio`, timestamps. Index `ix_broker_profiles_status_requested` (`verification_status`, `verification_requested_at`): admin `brokerVerification` filter and the PENDING queue, oldest request first.

**otp_challenges**: `id`, `public_id` (ULID, returned to clients as `challengeId`), `phone`, `purpose` (`LOGIN`, `VERIFY_PHONE`, `ENQUIRY`), `code_hash`, `attempts`, `expires_at`, `consumed_at`, `request_ip`, `created_at`. Index (`phone`, `created_at`) for rate limiting. Purged after 7 days.

**refresh_tokens**: `id`, `user_id` FK, `token_hash` UNIQUE, `family_id` (ULID, one per login session), `client` (`WEB`, `ANDROID`, `IOS`), `expires_at`, `revoked_at`, `replaced_by_id`, `created_at`, `user_agent`, `ip`.

### location

**states**: `id`, `code` (`UP`), `name`.

**cities**: `id`, `public_id`, `state_id` FK, `name`, `slug` UNIQUE (`lucknow`), `is_active`, `bigha_in_sqft DECIMAL(12,2)`, `biswa_in_sqft DECIMAL(12,2)`, `listing_expiry_days`, `latitude`, `longitude`, `sort_order`.

**localities**: `id`, `public_id`, `city_id` FK, `name`, `slug` (UNIQUE per city), `pincode`, `latitude`, `longitude`, `is_active`, `aliases` (JSON, e.g. alternative spellings for search). UNIQUE (`city_id`, `slug`).

Seed (`R__location_seed.sql`, idempotent upserts with fixed `public_id`s): UP; Lucknow and Balrampur, plus initial localities (Lucknow: Gomti Nagar, Hazratganj, Indira Nagar, Aliganj, Alambagh, Jankipuram; Balrampur: Civil Lines, Station Road). The list is provisional until the business supplies the curated one. `bigha_in_sqft`, `biswa_in_sqft` and `listing_expiry_days` stay NULL until confirmed.

### media

**media_assets**: `id`, `public_id`, `owner_user_id`, `kind` (`IMAGE`, `DOCUMENT`), `storage_key`, `mime_type`, `size_bytes`, `width`, `height`, `variants` (JSON: thumb/card/large keys), `checksum_sha256`, `status` (`UPLOADED`, `PROCESSED`, `FAILED`, `ORPHANED`), timestamps. UNIQUE (`owner_user_id`, `checksum_sha256`): one asset per owner and content (dedup; replaces the non-unique index, `V202612042100`). Only `PROCESSED` is written today; `UPLOADED`/`FAILED`/`ORPHANED` are reserved for an orphan-cleanup job.

### listing

**properties**: the core table.

| Column | Notes |
|---|---|
| `id`, `public_id`, `slug` | slug generated from title + locality |
| `posted_by_user_id` | → identity (no FK) |
| `poster_type` | `OWNER`, `BROKER` |
| `transaction_type` | `SALE`, `RENT` |
| `property_type` | `APARTMENT`, `INDEPENDENT_HOUSE`, `VILLA`, `BUILDER_FLOOR`, `PLOT`, `SHOP`, `OFFICE`, `WAREHOUSE`, `SHOWROOM`, `AGRICULTURAL_LAND` |
| `status` | `DRAFT`, `PENDING_REVIEW`, `ACTIVE`, `PAUSED`, `REJECTED`, `SUSPENDED`, `SOLD`, `RENTED`, `EXPIRED` |
| `title`, `description` | `VARCHAR(150)`, `TEXT` |
| `city_id`, `locality_id` | → location (no FK) |
| `address_line`, `landmark`, `pincode`, `latitude`, `longitude`, `show_exact_location` | `address_line` `VARCHAR(300)` (API `addressLine` maxLength; widened from 255 by `V202612042000`) |
| `price` | `BIGINT` rupees (sale price or monthly rent) |
| `price_negotiable`, `maintenance_monthly`, `security_deposit` | |
| `area_value`, `area_unit`, `area_sqft` | `area_unit`: `SQFT`, `SQYD`, `SQM`, `ACRE`, `BIGHA`, `BISWA` |
| `carpet_area_sqft`, `plot_length_ft`, `plot_width_ft` | optional |
| `bedrooms`, `bathrooms`, `balconies`, `floor_number`, `total_floors` | nullable (not relevant for plots/land) |
| `furnishing` | `UNFURNISHED`, `SEMI_FURNISHED`, `FURNISHED` |
| `facing`, `age_years`, `possession_status` (`READY`, `UNDER_CONSTRUCTION`), `available_from` | |
| `ownership_type` | `FREEHOLD`, `LEASEHOLD`, `POWER_OF_ATTORNEY`, `CO_OPERATIVE` |
| `rera_project_id` | optional |
| `attributes` | `JSON` for rare, type-specific fields (road width, boundary wall, …) |
| `is_featured`, `featured_until` | featured = `featured_until` in the future (owner boost or broker allowance, REQ-005; written by subscription through `FeaturedListingPort`, search puts these first). `is_featured` is unused (kept, always FALSE). The featured-first `ORDER BY (featured_until > now) DESC, …` cannot use an index for ordering, so search sorts the city's matching rows (filesort); fine at launch volume. Above ~50k active listings in one city, add a maintained featured flag to `idx_search_main` or a separate featured query. |
| `published_at`, `expires_at`, `view_count`, `enquiry_count` | counters updated asynchronously. `expires_at` = approval time + `cities.listing_expiry_days` (NULL = no expiry); set again on every approval (also after RENEW) |
| `rejection_reason_code`, `rejection_note` | last moderator REJECT (`VARCHAR(50)`, `VARCHAR(1000)`), shown to the poster; cleared on resubmit/renew/approval (`V202612042300`) |
| `status_before_suspension` | `ACTIVE` or `PAUSED` while `SUSPENDED` (REINSTATE restores it, or `EXPIRED` once `expires_at` has passed; REQ-002 rule 9), else NULL; case-sensitive CHECK (`V202612042330`) |
| `submitted_at` | when the listing last entered `PENDING_REVIEW` (submit, renew, material edit of a live listing); review-queue order (`V202612042300`) |
| timestamps, `deleted_at`, `version` | |

Enum columns of `properties` and `media_assets` have CHECK constraints compared case-sensitively (`col COLLATE utf8mb4_bin IN (...)`, `V202612042100`).

Indexes:
- `idx_search_main (city_id, status, transaction_type, property_type, price)`
- `idx_search_locality (locality_id, status, transaction_type, price)`
- `idx_poster (posted_by_user_id, status)`
- `idx_expiry (status, expires_at)` for the expiry job (skips soft-deleted rows)
- `idx_review_queue (status, submitted_at)` for the moderation queue (oldest submitted first)
- `FULLTEXT ft_title_desc (title, description)`

**property_media**: `property_id` FK, `media_asset_id` (→ media, no FK), `sort_order`, `is_cover`, `caption`. PK (`property_id`, `media_asset_id`).

**amenities**: `id`, `code` UNIQUE (`LIFT`, `POWER_BACKUP`, `PARKING`, `GATED`, `BOREWELL`, …), `label`, `category`, `applicable_types` (JSON).
**property_amenities**: (`property_id` FK, `amenity_id` FK) PK.

**shortlists**: (`user_id`, `property_id` FK) PK, `created_at`.

Implemented in `V202612041700__media_init.sql` and `V202612041710__listing_init.sql` (2026-12-04). Notes:
- `area_sqft` is computed by the application, not a generated column: bigha/biswa factors live on `cities` (another module).
- `slug` is not unique; URLs carry `{slug}-{publicId}`.
- `property_media`, `property_amenities`, `shortlists` cascade on property delete (hard deletes only; normal deletes are soft).
- `amenities` is seeded by `R__listing_amenity_seed.sql` with a **provisional** starter list of 31 amenities in 5 categories (UTILITIES, SECURITY, BUILDING, LIFESTYLE, WORKPLACE). The product owner adds the rest later (approved 2026-12-04: "fill what you can, others will add later"). Never rename or reuse a code once listings use it.

### crm

**enquiries**: `id`, `public_id`, `property_id` (→ listing), `poster_user_id`, `buyer_user_id` (nullable), `buyer_name`, `buyer_phone`, `buyer_email`, `message`, `channel` (`FORM`, `CALL_CLICK`, `WHATSAPP_CLICK`), `source` (`WEB`, `ANDROID`, `IOS`), `lead_id` FK, `created_at`. Index (`poster_user_id`, `created_at`); a uniqueness/rate rule stops the same buyer phone + property more than once per 24 h.

**leads**: `id`, `public_id`, `owner_user_id` (the broker/owner who works the lead), `city_id` (→ location; REQ-003 r8: lead city = first enquiry's listing city; manual leads pick one of the broker's cities (T-012); later enquiries from other cities join the lead and keep its city), `assigned_to_user_id` (future: agency staff), `contact_name`, `contact_phone`, `contact_email`, `source` (`ENQUIRY`, `MANUAL`, `REFERRAL`, `WALK_IN`), `stage` (`NEW`, `CONTACTED`, `SITE_VISIT_SCHEDULED`, `NEGOTIATION`, `WON`, `LOST`), `lost_reason`, `requirement` (JSON: budget min/max, types, localities, bedrooms), `interested_property_ids` (JSON), `next_follow_up_at` (denormalized for list sorting), `last_activity_at`, timestamps, `deleted_at`, `version`.
One live lead per contact per owner: generated column `active_phone = IF(deleted_at IS NULL, contact_phone, NULL)` with UNIQUE (`owner_user_id`, `active_phone`) (MySQL allows repeated NULLs, so soft-deleted rows don't collide).
Index (`owner_user_id`, `stage`, `next_follow_up_at`); index (`owner_user_id`, `city_id`, `stage`) for the city filter of the lead list.

**lead_activities**: `id`, `lead_id` FK, `actor_user_id`, `type` (`NOTE`, `CALL`, `WHATSAPP`, `SMS`, `EMAIL`, `STAGE_CHANGE`, `VISIT`), `body`, `metadata` JSON, `created_at`.

**follow_ups**: `id`, `public_id`, `lead_id` FK, `due_at`, `note`, `status` (`PENDING`, `DONE`, `MISSED`, `CANCELLED`), `completed_at`, `reminder_sent_at`, timestamps. Index (`status`, `due_at`) for reminder job.

**site_visits**: `id`, `public_id`, `lead_id` FK, `property_id` (→ listing, nullable for off-platform property), `scheduled_at`, `status` (`SCHEDULED`, `COMPLETED`, `CANCELLED`, `NO_SHOW`), `outcome_note`, `feedback_rating`, timestamps.

Implemented in `V202612051000__crm_init.sql` (2026-12-05, T-011). Notes:
- `enquiries.city_id` added (listing's city at enquiry time, index (`city_id`, `created_at`)) so enquiries and reports are city-aware without cross-module joins.
- 24 h rule: index (`property_id`, `buyer_phone`, `created_at`); the service locks the poster's live lead row (`SELECT … FOR UPDATE`, READ COMMITTED) before checking it, and retries the whole write (at most 3 attempts in total) when two first enquiries race on UNIQUE (`owner_user_id`, `active_phone`) or hit a lock conflict. There is deliberately no check before a signed-out buyer's OTP is verified (it would reveal whether a phone recently enquired), so a blocked buyer uses up the OTP. Window: `app.crm.enquiry-repeat-window` (24h).
- Other indexes: enquiries (`poster_user_id`, `created_at`) inbox, (`buyer_user_id`, `created_at`) sent list; lead_activities (`lead_id`, `created_at`); follow_ups (`status`, `due_at`) and (`lead_id`, `due_at`); site_visits (`lead_id`, `scheduled_at`).
- An enquiry writes a `NOTE` activity (body = message, `metadata` = `{kind: ENQUIRY, enquiryId, propertyId}` public ids); `lead_activities.actor_user_id` is nullable (anonymous buyer). `interested_property_ids` holds internal listing ids.
- `follow_ups` and `site_visits` also carry `version` (optimistic lock convention). Enum CHECKs are case-sensitive (`COLLATE utf8mb4_bin`).
- `enquiries.source` is always `WEB` until the contract carries the client (open).
- `properties.enquiry_count` (listing) is incremented atomically through `ListingLookupApi.recordEnquiry` in the enquiry's transaction (T-012a).

Pipeline (T-012), `V202612051300__crm_pipeline.sql`:
- `leads`: + `lost_note` VARCHAR(500) (optional note with LOST; `lost_reason` now holds a code from `app.crm.lost-reasons`, cleared when the lead leaves LOST), + `notes` VARCHAR(2000); index (`owner_user_id`, `next_follow_up_at`) for the unfiltered list sorted by next follow-up, the follow-up due filters and dashboard counts. `next_follow_up_at` = earliest PENDING follow-up and `last_activity_at` are bookkeeping columns updated without a `version` bump (so logging a call does not make the broker's next PATCH stale); `version` guards user edits (PATCH sends it, 409 VERSION_CONFLICT). Archive = `deleted_at` (REQ-003 r7); archiving cancels the lead's PENDING follow-ups (and their reminders) and SCHEDULED visits.
- `lead_activities`: + `public_id` CHAR(26) UNIQUE (API id; rows that existed before were backfilled with a deterministic id in the ULID alphabet); type CHECK + `FOLLOW_UP`. System entries: `STAGE_CHANGE` (`metadata` fromStage, toStage, lostReason; `auto: true` when a site visit moved it), `VISIT` and `FOLLOW_UP` (`metadata` siteVisitId / followUpId, action).
- `follow_ups`: + `owner_user_id` (copied from the lead, backfilled; owner-scoped lookups and the daily summary) and `outcome_note`; index (`owner_user_id`, `status`, `due_at`). Each PENDING follow-up has one IN_APP `FOLLOW_UP_DUE` notification scheduled at `due_at` (target FOLLOW_UP); reschedule moves it, done/cancel withdraw it (`NotificationApi.cancelUpcoming`). `reminder_sent_at` stays unused; `MISSED` is not set yet.
- `site_visits`: + `owner_user_id` (backfilled), + `note` VARCHAR(500) (scheduling note); CHECK `feedback_rating` 1-5; index (`owner_user_id`, `scheduled_at`) for the calendar, dashboard and daily summary.
- **crm_daily_summaries**: `owner_user_id`, `summary_date` DATE (local day in `app.crm.time-zone`), `created_at`; PK (`owner_user_id`, `summary_date`). The 08:00 job inserts the claim (`INSERT IGNORE`) and the DAILY_SUMMARY notification in one transaction, so it is sent once per broker per day whatever the number of instances.
- Concurrency: every CRM write locks the lead row first (`SELECT … FOR UPDATE`), like the enquiry upsert, so writes on one lead are serialised (child inserts take a shared FK lock on the lead; two writers would otherwise deadlock when both then update it).

### subscription

**plans** (`V202612052000`, REQ-005): `id`, `code` UNIQUE (`OWNER_FREE`, `OWNER_EXTRA_LISTING`, `OWNER_FEATURED`, `BROKER_STARTER`, `BROKER_PRO`, `BROKER_BUSINESS`), `audience` (`OWNER`, `BROKER`), `kind` (`PLAN` = what a user is on, one at a time; `ADD_ON` = bought on top), `name`, `price_paise` (excl. GST), `duration_days` (PLAN: one billing month; ADD_ON: how long it lasts), `quarterly_discount_pct`, `yearly_discount_pct` (0–90), typed limits (NULL = unlimited) `max_active_listings`, `max_operating_cities`, `max_open_leads`, flags `crm_enabled`, `sms_reminders`, `daily_summary_sms`, `priority_review`, `featured_per_month`, `is_active`, `sort_order`, timestamps, `version`. Typed columns instead of a JSON `features` blob: the limits are enforced by code and edited by admins, so they need types and CHECKs. Seeded with REQ-005's starting values; admins edit them after.

**subscriptions** (`V202612061000`, REQ-005 r7-r8, ADR-011): one row per purchase of a PLAN or ADD_ON. `id`, `public_id`, `user_id` (identity, no FK), `plan_id` FK, `plan_snapshot` JSON (price, discounts, limits frozen at purchase), `billing_months` (1/3/12 for a PLAN, NULL for an ADD_ON), `status` (`PENDING_PAYMENT`, `ACTIVE`, `SCHEDULED` = lower plan starting when the current paid plan ends, `EXPIRED`, `CANCELLED`), `starts_at`, `ends_at` (NULL only while `PENDING_PAYMENT`/`CANCELLED`; set at activation: a same-plan renewal is a new row starting at the current end, an upgrade ends the current row now (`EXPIRED`; its not-yet-started extensions `CANCELLED`), a lower plan is `SCHEDULED` after the last one, later rows are shifted back so the chain stays gap-free), `property_id` (featured boost target, listing id, no FK; NULL otherwise), `reminder_sent_at` (3-day renewal reminder claim, sent once), timestamps, `version`. Indexes: (`user_id`, `status`, `ends_at`) current/scheduled plan; (`user_id`, `plan_id`, `status`, `ends_at`) active add-ons per user (extra-listing slots); (`status`, `ends_at`) expiry, activation of SCHEDULED and reminder jobs; (`property_id`) boosts of a listing.

**payments**: one per checkout (one Razorpay order). `id`, `public_id`, `subscription_id` FK, `user_id`, `amount_paise` (> 0; charged = price - credit, no GST while the business is not GST-registered), `credit_paise` (pro-rata upgrade credit: quoted at checkout, replaced by the credit applied at confirmation, default 0), `currency` (`INR` only), `gateway` (`RAZORPAY` only), `gateway_order_id` UNIQUE, `gateway_payment_id` UNIQUE NULL, `status` (`CREATED`, `PAID`, `FAILED`, `REFUND_DUE` (`V202612061400`): captured but not applied because the upgrade credit it relied on was gone at confirmation, REQ-005 r8 A; admin refunds by hand; PAID and REFUND_DUE require `paid_at` and `gateway_payment_id`), `failure_reason` (Razorpay error code; `CHECKOUT_EXPIRED` / `CHECKOUT_REPLACED` for unpaid checkouts cancelled after `app.subscription.checkout-ttl` or by a newer upgrade checkout; `REFUND_DUE`), `paid_at`, timestamps, `version`. Index (`user_id`, `created_at`) payment history. No card/UPI data. A purchase that costs 0 after credit has no payment row. No refunds in the app (admin handles them in Razorpay), so no `REFUNDED` status. GST invoice fields come when the business registers.

**payment_webhook_events**: idempotency + audit. `id`, `gateway`, `event_id`, `event_type`, `payload` JSON (Razorpay payloads carry no card numbers; `email`, `contact`, `vpa`, `card`, `bank_account`, `notes`, `customer_details` are removed before storing), `received_at`. `event_id` = `X-Razorpay-Event-Id`, or the body's SHA-256 when absent. UNIQUE (`gateway`, `event_id`): the handler inserts first; a duplicate key means already processed.

**subscription_accounts** (`V202612071000`): one lock row per buyer. `user_id` PK (identity id, no FK), `created_at`. Every checkout and payment settlement of a user takes `SELECT … FOR UPDATE` on it first (created in its own short transaction on first use), so they are serialised even with no running or pending purchase rows; lock order: this row, the payment row, the user's purchase rows. Identity's `users` table is never locked from subscription.

**featured_uses**: broker monthly featured allowance (`plans.featured_per_month`). `id`, `user_id`, `property_id`, `month` DATE (first day of the IST calendar month, CHECK), `created_at`. UNIQUE (`user_id`, `month`, `property_id`) serves the monthly count and stops a listing counting twice. Featured state itself stays on `properties.featured_until` (listing).

### moderation

**moderation_actions**: `id`, `target_type` (`PROPERTY`, `USER`, `BROKER_PROFILE`), `target_id`, `moderator_user_id`, `action` (`APPROVE`, `REJECT`, `SUSPEND`, `REINSTATE`, `VERIFY`), `reason_code`, `note`, `created_at`. Index (`target_type`, `target_id`).

Implemented: `moderation_actions` in `V202612042200__moderation_init.sql` (2026-12-04, case-sensitive CHECKs). `reports` comes later with abuse reporting. `cities.listing_expiry_days` seeded to 90, `bigha_in_sqft` 8740.00 and `biswa_in_sqft` 437.00 for Lucknow and Balrampur (REQ-002 rules 5 and 7; only set when NULL). Every listing decision (`target_type` `PROPERTY`, `target_id` = `properties.id`) and broker verification decision (`BROKER_PROFILE`, `target_id` = `broker_profiles.user_id`) writes one row in the same transaction as the state change (T-008).

**reports**: `id`, `public_id`, `reporter_user_id` (nullable), `target_type`, `target_id`, `reason` (`FAKE`, `ALREADY_SOLD`, `WRONG_INFO`, `FRAUD`, `SPAM`, `OTHER`), `details`, `status` (`OPEN`, `ACTIONED`, `DISMISSED`), `resolved_by_user_id`, `resolved_at`, `created_at`.

### notification

**notifications**: `id`, `user_id` (nullable), `channel` (`SMS`, `EMAIL`, `PUSH`, `WHATSAPP`, `IN_APP`), `template_code`, `recipient`, `payload` JSON, `status` (`PENDING`, `SENT`, `FAILED`), `attempts`, `last_error`, `scheduled_at`, `sent_at`, `read_at` (in-app), timestamps. Index (`status`, `scheduled_at`).

Implemented: `notifications` in `V202612051100__notification_init.sql` (2026-12-05, T-013, REQ-004), plus `public_id` (in-app items are addressed by it), `version`, case-sensitive CHECKs on `channel`/`status`, `attempts >= 0`. Indexes: (`status`, `scheduled_at`) for the dispatcher (`FOR UPDATE SKIP LOCKED`); the original inbox indexes (`user_id`, `channel`, `created_at`) and (`user_id`, `channel`, `read_at`) were replaced in `V202612051200` (below). Outbox: rows are written in the caller's transaction; IN_APP rows are stored as `SENT` at once and never dispatched (since `V202612051200`, below); SMS rows stay `PENDING` until sent. The dispatcher claims due rows in a short transaction (`attempts` + 1, `scheduled_at` pushed forward by a lease), sends outside any transaction and records the result per row (optimistic `version`); a crash mid-send makes the row due again after the lease (at-least-once). Failures are retried with exponential backoff and `FAILED` after the configured attempts (`last_error` holds a code, never a phone or payload). `payload` holds template variables only. `device_tokens` comes with push.

`V202612051200__notification_target_and_inbox.sql` (2026-12-05, T-012a): nullable `target_type` (`ENQUIRY`, `LEAD`, `FOLLOW_UP`, `SITE_VISIT`, case-sensitive CHECK) and `target_public_id` CHAR(26) (both set or both NULL): the in-app item's link target (public id of a crm row; no FK, cross-module). IN_APP rows are now always stored `SENT` (existing PENDING ones converted) and the dispatcher never claims them, so `scheduled_at` keeps the intended time. For IN_APP, `sent_at` = when the item becomes visible: the enqueue time, or `scheduled_at` when that is later. Inbox visibility: the user's IN_APP rows with `scheduled_at <= now`, ordered `scheduled_at DESC, id DESC`; unread count, mark-read and read-all use the same rule. Indexes replaced: (`user_id`, `channel`, `created_at`) → (`user_id`, `channel`, `scheduled_at`) for the list; (`user_id`, `channel`, `read_at`) → (`user_id`, `channel`, `read_at`, `scheduled_at`) for unread count / read-all. `V202612051310__notification_target_index.sql` (T-012): index (`target_type`, `target_public_id`) for withdrawing a target's upcoming items.
Writers: an accepted enquiry (crm) enqueues, in its transaction, `ENQUIRY_RECEIVED` SMS (poster's phone) + IN_APP (target `LEAD`) and `ENQUIRY_CONFIRMATION` SMS (buyer's phone) + IN_APP when the buyer has an account (target `ENQUIRY`); payload `buyerName`, `propertyTitle` only. SMS payload values are cut to `app.notification.sms-variable-max-length` (default 30, ending in `…`; DLT variable limit); IN_APP rows keep the full values. Since T-025 SMS rows may carry a target too (FOLLOW_UP_DUE SMS on plans with `sms_reminders`), so withdrawing a follow-up removes its pending SMS as well; only IN_APP targets are shown as links.

**device_tokens**: `id`, `user_id`, `platform`, `token` UNIQUE, `last_seen_at`.

### shared

**audit_log**: `id`, `actor_user_id`, `action`, `entity_type`, `entity_id`, `changes` JSON, `ip`, `created_at`. Append-only. Holds admin actions and sensitive changes.

Event publication registry (Spring Modulith, if ADR-002 is accepted): `event_publication` (framework-managed).

## 4. Data lifecycle & privacy

- Listings auto-expire after `cities.listing_expiry_days` (90 for Lucknow and Balrampur): an hourly job (`app.listing.expiry-job.cron`) moves ACTIVE listings past `expires_at` to EXPIRED. Posters can renew (EXPIRED → PENDING_REVIEW, REQ-002 rule 6).
- OTP rows are purged after 7 days. Refresh tokens are purged 30 days after expiry.
- User deletion request: anonymize PII in `users`, `enquiries`, `leads` (where the user is the buyer), and keep aggregate counts. The process is documented under DPDP Act obligations.
- Phone numbers are visible only according to the privacy rules in `architecture.md` §5.

## 5. Capacity assumptions (first year)

≤ 50k properties, ≤ 300k media assets (~5 variants on disk), ≤ 100k users, ≤ 500k enquiries. A single MySQL 8 instance on the VPS is comfortably sufficient. Revisit at 10× these numbers.

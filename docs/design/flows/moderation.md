# Flow: Listing moderation & broker verification (staff)

**Goal:** every listing is checked before it goes live; staff can take listings down and bring them back; brokers are verified before they can post.
**Roles:** listing review MODERATOR or ADMIN; broker verification ADMIN only (contract `/admin/*`).

## Routes (web, lazy `admin` chunk)
| Route | Screen | Roles |
|---|---|---|
| `/admin` → `/admin/moderation` | Review queue | MODERATOR, ADMIN |
| `/admin/moderation/:id` | Listing review detail + decision dialog | MODERATOR, ADMIN |
| `/admin/brokers` | Broker verification queue | ADMIN |
| `/admin/cities` | Cities & localities (existing) | ADMIN |
Header "Admin" link (staff only) → `/admin/moderation`; admin sub-nav: Listing review · Broker verification · Cities (last two ADMIN only).

## Steps — listing
1. Queue: `GET /admin/moderation/properties?status&city&page&size` (default PENDING_REVIEW, oldest submitted first). Filters live in the URL.
2. Open a row → `GET /properties/{id}` (staff may view any status): photos, all fields, description, poster.
3. Actions by status (backend enforces): PENDING_REVIEW → Approve / Reject; ACTIVE, PAUSED → Suspend; SUSPENDED → Reinstate.
4. Dialog → `POST …/{id}/decision` `{action, reasonCode?, note?, version}`. Reject/Suspend require a reason (7 codes); note optional ≤ 1000.
5. Success → back to queue with "Approved: {title}" status message; queue refetches.

## Steps — broker
1. `GET /admin/users?brokerVerification=PENDING` (oldest first) → cards with agency, RERA, office, cities, experience.
2. Verify → `POST /admin/brokers/{userId}/verification {action: VERIFY}`.
3. Reject → dialog, reason text required (≤ 50) → `{action: REJECT, reasonCode}`.

## States
| State | Queue | Detail | Brokers |
|---|---|---|---|
| loading | 3 row skeletons | title + block skeleton | 2 card skeletons |
| empty | "All caught up" (pending) / "No listings" | — | "All caught up" |
| error | ErrorState + Retry | ErrorState + Retry | ErrorState + Retry |
| success | status message after a decision | — | "Verified {name}." |
| no-permission | RequireRole: "You don't have access to this page" | same | same (MODERATOR) |

## Error codes → copy
| Code | Message |
|---|---|
| SELF_MODERATION_NOT_ALLOWED (403) | "You can't review your own listing or profile. Ask another moderator." |
| VERSION_CONFLICT (409) | "This listing changed since you opened it. Reload to see the latest version, then decide again." + **Reload listing** button |
| INVALID_STATUS_TRANSITION (409) | "This decision no longer applies: the status has changed. Reload and check again." |
| REASON_CODE_REQUIRED / INVALID_REASON_CODE (400) | "Choose a reason." / "That reason is not accepted. Choose another reason." |
| BROKER_PROFILE_NOT_FOUND / LISTING_NOT_FOUND (404) | "This broker profile / listing no longer exists." |

## Reason codes (provisional, `app.moderation.rejection-reasons`)
INCOMPLETE_DETAILS "Incomplete details" · POOR_PHOTOS "Poor or missing photos" · DUPLICATE_LISTING "Duplicate listing" · MISLEADING_PRICE "Misleading price" · WRONG_LOCATION "Wrong location" · PROHIBITED_CONTENT "Prohibited content" · OTHER "Other". No endpoint lists them yet; the web keeps labels in `features/listings/rejectionReasons.ts`.

## Poster side
See `screens/my-listings.md`: REJECTED shows reason + note with Edit & resubmit / Resubmit; EXPIRED offers Renew (back to review).

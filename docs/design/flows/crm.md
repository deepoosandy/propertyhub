# Flow: Enquiry → Lead → Follow-up → Site visit → Won/Lost (broker CRM) + enquiry inbox

**Goal:** a VERIFIED broker, mostly on a phone in the field, sees who to call today, contacts them in one tap, and moves each lead to Won or Lost without losing track. Owners see the enquiries they received; buyers see the enquiries they sent.
**Sources:** REQ-003, architecture.md §3.4 "Enquiry → lead", database-design.md `crm`, contract `/me/enquiries/*`, `/crm/*`.
**Screens:** `screens/crm.md`, `screens/enquiry-inbox.md`. Tokens: `design-system.md`.

## Who sees what
| User | `/crm/*` | `/me/enquiries/received` | `/me/enquiries/sent` |
|---|---|---|---|
| Broker, `brokerProfile.verificationStatus = VERIFIED` (and entitled) | Full CRM | Yes (each row links to its lead via `Enquiry.leadId`) | Yes |
| Broker, `UNVERIFIED` / `PENDING` / `REJECTED` | Gate screen explaining verification (no CRM data) | Yes | Yes |
| Owner (no BROKER role) | Not linked in nav; direct URL → API 403 `CRM_ACCESS_DENIED` → gate "The CRM is for brokers" + Become a broker | Yes | Yes |
| Broker refused with `CRM_ACCESS_DENIED` (e.g. not entitled) | Neutral gate "The CRM isn't available on your account right now" (no "become a broker") | Yes | Yes |
| Buyer / any logged-in user | Same as owner | Shows empty state if no listings | Yes |
| Anonymous | → login sheet (OTP), then continue | → login | → login |

The UI picks the screen from `GET /me` (roles + `verificationStatus`) only to choose navigation and the gate copy. **The API decides access** (entitlement check): any `403` from `/crm/*` shows the gate, whatever `/me` said.

## Routes (web)
| Route | Screen | API |
|---|---|---|
| `/crm` | Dashboard ("Today") | `GET /crm/dashboard` (counts incl. `visitsThisWeek`, `stageCounts`), `GET /crm/leads?followUpDue=OVERDUE`, `?followUpDue=TODAY`, `?stage=NEW&sort=CREATED`, `GET /crm/site-visits?from&to` (today) |
| `/crm/leads?stage=&q=&due=&source=&city=&view=` | Leads list (mobile) / board (desktop, `view=list` for the list) | `GET /crm/leads` (default `sort=NEXT_FOLLOW_UP`) |
| `/crm/leads/new` | Add lead | `POST /crm/leads` |
| `/crm/leads/:id` | Lead detail | `GET /crm/leads/{id}`, `PATCH`, `POST …/activities`, `…/follow-ups`, `…/site-visits`, `…/archive`, `…/unarchive`; older timeline `GET …/activities?page=1..` |
| `/notifications` | In-app notifications (bell "See all") | `GET /me/notifications`, `POST /me/notifications/{id}/read`, `…/read-all`; bell badge `GET /me/notifications/unread-count` (poll 60 s while visible + on focus) |
| `/crm/leads/:id/edit` | Edit lead | `PATCH /crm/leads/{id}` |
| `/crm/visits?week=` | Site visits (week agenda) | `GET /crm/site-visits?from&to`, `PATCH /crm/site-visits/{id}` |
| `/me/enquiries/received` | Owner inbox | `GET /me/enquiries/received` |
| `/me/enquiries/sent` | Buyer "Enquiries sent" | `GET /me/enquiries/sent` |

Filters/search live in the URL query (shareable, back-button safe).

## Steps — broker
1. **Enquiry arrives.** Buyer enquires on a listing (marketplace flow). Backend creates the enquiry and upserts the poster's lead for that buyer phone (repeat enquiries join one lead, stage unchanged by the UI). Broker gets SMS/push (notification module) → deep link `/crm/leads/:id`.
2. **Triage on Dashboard.** "Today" shows: overdue follow-ups (top, danger), follow-ups due today, visits today, new leads, plus counts. Each row has inline **Call** and **WhatsApp**.
3. **Contact.** Tapping Call/WhatsApp on a lead:
   - immediately `POST /crm/leads/{id}/activities` `{type: CALL | WHATSAPP}` (fire-and-forget; failure does not block the call), then opens `tel:+91{phone}` / `https://wa.me/91{phone}?text=…` (prefill "Hi {name}, this is {broker name} from PropertyHub regarding your property enquiry.").
   - When the user returns to the tab (`visibilitychange`), a **"How did it go?"** sheet offers: note (optional), "Mark as Contacted" (only if stage is NEW), "Schedule follow-up" (quick picks). Dismissable; nothing is required.
   - Stage changes are **always explicit user actions** sent as `PATCH {stage, version}`; the UI never infers a stage.
4. **Follow-up.** Schedule from lead detail or the "How did it go?" sheet: quick picks *Later today 6 PM · Tomorrow 10 AM · In 3 days · Next week · Pick date & time* + note. Complete (`status: DONE`, optional note), Reschedule (`dueAt`), Cancel (`status: CANCELLED`). `MISSED` is set by the backend; UI only displays it.
5. **Site visit.** Schedule: date/time, property (pick from the lead's interested properties, or "Other / off-platform" = no `propertyId`), note. After the visit: **Completed** (outcome note, optional `feedbackRating` 1–5), **No-show**, **Cancel**, or **Reschedule** (`scheduledAt`). Scheduling moves a NEW/CONTACTED lead to `SITE_VISIT_SCHEDULED` (backend rule, REQ-003 r5); the UI refetches the lead after every mutation.
6. **Negotiation → Won / Lost.** Stage picker on lead detail (any move, incl. reopening WON/LOST). **Lost requires a reason** from the fixed list (`lostReason` codes BUDGET_MISMATCH, BOUGHT_ELSEWHERE, NOT_INTERESTED, NOT_REACHABLE, LOCATION_MISMATCH, OTHER; UI labels its own) + optional note (`lostNote` ≤500). Won asks for confirmation, then toast "Lead marked as won."
7. **Manual lead.** "+ Add lead" (dashboard, list, CRM bottom bar): name, phone (+91), email, source (Manual / Referral / Walk-in), city (required; broker's `operatingCities`), requirement, notes. Duplicate phone → `409 LEAD_DUPLICATE` → "You already have a lead for this number." + **Open existing lead** (Problem member `leadId`).
8. **Interested properties.** Lead detail → "+ Add": My listings (`GET /me/properties?status=ACTIVE`) or search in the lead's city (`GET /properties`); `PATCH interestedPropertyIds`. Refused → `400 PROPERTY_NOT_ALLOWED` copy below.
9. **Archive.** More → Archive lead → confirm dialog "Archive this lead?" (leaves lists, cancels open follow-ups and visits, history kept) → Archive. Restore needs no confirm (`409 LEAD_DUPLICATE` on restore links to the live lead).
10. **Conflicts.** `409 VERSION_CONFLICT` → toast "This lead changed elsewhere. Reloaded with the latest details." + refetch. `409 CONCURRENT_UPDATE` (any CRM write: lock failure, nothing written) → one automatic retry, then toast "Someone updated this at the same moment. Please try again."

## Steps — owner and buyer
- **Notification deep links:** LEAD target → `/crm/leads/:id` only for a BROKER with `verificationStatus = VERIFIED`; everyone else (owners, unverified brokers) → `/me/enquiries/received`. FOLLOW_UP → `/crm`, SITE_VISIT → `/crm/visits`, ENQUIRY → `/me/enquiries/sent`.
- **Owner:** notification → `/me/enquiries/received` → list newest first → row shows buyer, phone, message, property, time → **Call** / **WhatsApp** (plain `tel:`/`wa.me`, no CRM logging) → "View listing".
- **Buyer:** `/me/enquiries/sent` → which listings they enquired about and when; property status (e.g. SOLD) shown; tap → listing; Call/WhatsApp go through the normal marketplace contact flow on the details page.

## States
| Screen | Loading | Empty | Error | Other |
|---|---|---|---|---|
| Dashboard | count tiles + 3 row skeletons per section | all-zero → "You're all caught up" + "Add lead" | per-section ErrorState + Retry (one failing section never blanks the page) | 403 → gate |
| Leads list | 6 row skeletons; filter change keeps old list dimmed | no leads at all → "No leads yet. Enquiries on your listings appear here automatically." + "Add lead"; filtered → "No leads match" + "Clear filters" | ErrorState + Retry; load-more inline retry | 403 → gate |
| Lead detail | header + timeline skeleton | timeline empty → "No activity yet. Call or add a note." | 404 → "This lead no longer exists." + "Back to leads" | 409 stale version → toast "This lead changed elsewhere. Reloaded with the latest details." (auto refetch) |
| Add/edit lead | submit button loading | — | field errors inline (Problem `errors[]`); 409 duplicate | unsaved changes → confirm on leave |
| Follow-up / visit sheets | button loading | — | inline error in sheet, sheet stays open | past date → inline "Pick a time in the future" (UI hint only; API validates) |
| Visits | day-group skeletons | "No visits this week" + "Go to leads" | ErrorState + Retry | — |
| Inbox (both) | 4 row skeletons | received: "No enquiries yet" / "When someone enquires about your listing, it shows up here." + "Post property FREE" (always; the inbox does not load the user's listings); sent: "You haven't enquired about any property yet." + "Search properties" | ErrorState + Retry | 401 → login |
| Gate | — | — | — | copy per verification status (screens/crm.md) |

## Error codes (contract `code` → message)
| Situation | Message |
|---|---|
| `CRM_BROKER_NOT_VERIFIED` (403, member `verificationStatus`) | Gate per status (screens/crm.md); never a toast |
| `CRM_ACCESS_DENIED` (403) | No BROKER role: gate "The CRM is for brokers" + Become a broker; BROKER role: neutral gate "The CRM isn't available on your account right now" |
| `LEAD_DUPLICATE` (409, member `leadId`) | "You already have a lead for this number." + Open existing lead |
| `VERSION_CONFLICT` (409) | "This lead changed elsewhere. Reloaded with the latest details." |
| `CONCURRENT_UPDATE` (409, retryable, any CRM write) | auto-retry once, then "Someone updated this at the same moment. Please try again." |
| `LOST_REASON_REQUIRED` / `INVALID_LOST_REASON` (400) | inline "Tell us why this lead was lost." / "Pick a reason from the list." |
| `FOLLOW_UP_CLOSED` / `SITE_VISIT_CLOSED` (409) | "This follow-up/visit was already updated. Refreshing." |
| `TIME_IN_PAST` (400) | "Pick a time in the future." |
| `PROPERTY_NOT_ALLOWED` (400) | "This listing can't be added. Pick an active listing, one of your own, or one the buyer enquired about." |
| `CITY_NOT_SERVED` / `CITY_NOT_FOUND` (400) | under City: "That city isn't one of your operating cities." / "Pick a city from the list." |
| `LEAD_ARCHIVED` (409) | "This lead is archived. Restore it to make changes." |
| `INVALID_PHONE` | "Enter a 10-digit mobile number." |
| Enquiry form: `ENQUIRY_TOO_SOON` (429 + `Retry-After`) | "You already enquired about this property today. You can send another in about {n} hours." |
| Enquiry form: `OWN_LISTING_ENQUIRY` / `PHONE_NOT_VERIFIED` / `RATE_LIMITED` / `OTP_REQUIRED` | own listing / log in with your mobile number / try again later / switches to the OTP step |

## Resolved (contract of 2026-12)
Open questions 1–5 and contract gaps 1–6 of the first draft are closed: any stage move incl. reopen; visit scheduling moves NEW/CONTACTED forward (backend); fixed lost-reason codes; `LeadUpdate.contactPhone` editable (duplicate → 409); archive/unarchive endpoints; `GET /crm/leads` has `source`, `city`, `sort`; dashboard has `stageCounts` + `visitsThisWeek`; `Lead` has `city`, `lostReason`, `interestedProperties`; `SiteVisit.feedbackRating`; `Enquiry.leadId`; Problem codes as above.

## Remaining gaps (web)
- `NotificationTarget` for FOLLOW_UP / SITE_VISIT carries only that item's id (no lead id, no lookup endpoint), so the bell opens `/crm` (Today) / `/crm/visits` instead of the lead.
- No broker-profile edit screen yet (`PUT /me/broker-profile` exists): gate CTAs link to the Account page broker section, which shows the status only.

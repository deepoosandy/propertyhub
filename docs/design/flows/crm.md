# Flow: Enquiry → Lead → Follow-up → Site visit → Won/Lost (broker CRM) + enquiry inbox

**Goal:** a VERIFIED broker, mostly on a phone in the field, sees who to call today, contacts them in one tap, and moves each lead to Won or Lost without losing track. Owners see the enquiries they received; buyers see the enquiries they sent.
**Sources:** REQ-003, architecture.md §3.4 "Enquiry → lead", database-design.md `crm`, contract `/me/enquiries/*`, `/crm/*`.
**Screens:** `screens/crm.md`, `screens/enquiry-inbox.md`. Tokens: `design-system.md`.

## Who sees what
| User | `/crm/*` | `/me/enquiries/received` | `/me/enquiries/sent` |
|---|---|---|---|
| Broker, `brokerProfile.verificationStatus = VERIFIED` (and entitled) | Full CRM | Yes (each row links to its lead when the API gives `leadId`, see gaps) | Yes |
| Broker, `UNVERIFIED` / `PENDING` / `REJECTED` | Gate screen explaining verification (no CRM data) | Yes | Yes |
| Owner (no BROKER role) | Not linked in nav; direct URL → redirect to `/me/enquiries/received` | Yes | Yes |
| Buyer / any logged-in user | Same as owner | Shows empty state if no listings | Yes |
| Anonymous | → login sheet (OTP), then continue | → login | → login |

The UI picks the screen from `GET /me` (roles + `verificationStatus`) only to choose navigation and the gate copy. **The API decides access** (entitlement check): any `403` from `/crm/*` shows the gate, whatever `/me` said.

## Routes (web)
| Route | Screen | API |
|---|---|---|
| `/crm` | Dashboard ("Today") | `GET /crm/dashboard`, `GET /crm/leads?followUpDue=OVERDUE`, `?followUpDue=TODAY`, `?stage=NEW`, `GET /crm/site-visits?from&to` (today, this week) |
| `/crm/leads?stage=&q=&due=` | Leads list (mobile) / board (desktop) | `GET /crm/leads` |
| `/crm/leads/new` | Add lead | `POST /crm/leads` |
| `/crm/leads/:id` | Lead detail | `GET /crm/leads/{id}`, `PATCH`, `POST …/activities`, `…/follow-ups`, `…/site-visits` |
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
5. **Site visit.** Schedule: date/time, property (pick from the lead's enquired properties, or "Other / off-platform" = no `propertyId`), note. After the visit: **Completed** (outcome note, rating — see gaps), **No-show**, **Cancel**, or **Reschedule** (`scheduledAt`). Whether scheduling a visit moves the stage to `SITE_VISIT_SCHEDULED` is a backend rule (open question); the UI refetches the lead after every mutation.
6. **Negotiation → Won / Lost.** Stage picker on lead detail. **Lost requires a reason** (text, ≤300) in a confirm sheet. Won shows a success toast "Lead marked as won."
7. **Manual lead.** "+ Add lead" (dashboard, list, CRM bottom bar): name, phone (+91), email, source (Manual / Referral / Walk-in), requirement. Duplicate phone → `409` → "You already have a lead for this number." + **Open lead** link (needs existing lead id in the Problem, see gaps).

## Steps — owner and buyer
- **Owner:** notification → `/me/enquiries/received` → list newest first → row shows buyer, phone, message, property, time → **Call** / **WhatsApp** (plain `tel:`/`wa.me`, no CRM logging) → "View listing".
- **Buyer:** `/me/enquiries/sent` → which listings they enquired about and when; property status (e.g. SOLD) shown; tap → listing; Call/WhatsApp go through the normal marketplace contact flow on the details page.

## States
| Screen | Loading | Empty | Error | Other |
|---|---|---|---|---|
| Dashboard | count tiles + 3 row skeletons per section | all-zero → "You're all caught up" + "Add lead" | per-section ErrorState + Retry (one failing section never blanks the page) | 403 → gate |
| Leads list | 6 row skeletons; filter change keeps old list dimmed | no leads at all → "No leads yet. Enquiries on your listings appear here automatically." + "Add lead"; filtered → "No leads match" + "Clear filters" | ErrorState + Retry; load-more inline retry | 403 → gate |
| Lead detail | header + timeline skeleton | timeline empty → "No activity yet. Call or add a note." | 404 → "This lead no longer exists." + "Back to leads" | 409 stale version → "This lead was changed elsewhere. Reloaded with the latest details." (auto refetch) |
| Add/edit lead | submit button loading | — | field errors inline (Problem `errors[]`); 409 duplicate | unsaved changes → confirm on leave |
| Follow-up / visit sheets | button loading | — | inline error in sheet, sheet stays open | past date → inline "Pick a time in the future" (UI hint only; API validates) |
| Visits | day-group skeletons | "No visits this week" + "Go to leads" | ErrorState + Retry | — |
| Inbox (both) | 4 row skeletons | received: "No enquiries yet. Share your listing to get more views." + "My listings"; sent: "You haven't enquired about any property yet." + "Search properties" | ErrorState + Retry | 401 → login |
| Gate | — | — | — | copy per verification status (screens/crm.md) |

## Error codes (flow-specific; exact `code` strings not yet in the contract)
| Situation | Message |
|---|---|
| CRM not available (403, unverified / not entitled) | Gate screen; never a toast |
| Duplicate lead phone (409) | "You already have a lead for this number." + Open lead |
| Stale version (409) | "This lead was changed elsewhere. Reloaded with the latest details." |
| Stage transition not allowed (400/409) | "This stage change isn't allowed. Refresh and try again." |
| Lost without reason (400) | inline "Tell us why this lead was lost." |
| Follow-up/visit already closed (409) | "This was already updated. Refreshing." |
| Invalid phone | "Enter a 10-digit mobile number." |

## Open questions
1. Allowed stage transitions (backwards moves? reopen a LOST/WON lead?). UI shows all stages and relies on the API error until answered.
2. Does scheduling a site visit / completing one change the lead stage automatically (backend), or is it always manual?
3. Should Lost reasons be a fixed list (reportable) or free text? Contract is free text ≤300; design uses free text.
4. Can a broker edit a lead's phone? `LeadUpdate` has no `contactPhone`; design shows it read-only.
5. Is there lead delete/archive? No endpoint; design has none.

## Contract gaps (requests to the orchestrator; screens hide these parts until added)
1. `GET /crm/leads`: no `source` or `city` filter and no `sort` (need next-follow-up-first ordering). Leads have no city at all (DB + contract), although root CLAUDE.md §6 says enquiries/reports are city-aware and the mockup filters by city.
2. `/crm/dashboard`: no `stageCounts` and no `visitsThisWeek` (week count is derived from `GET /crm/site-visits`; stage counts cannot be without 6 extra calls).
3. `Lead`: no `lostReason`, no `interestedProperties` (DB has `interested_property_ids`); `LeadInput`/`LeadUpdate` cannot set interested properties.
4. `SiteVisit`: no `feedbackRating` (DB has `feedback_rating`) in schema or PATCH; POST accepts `note` but `SiteVisit` has no note field and the DB has no column for it.
5. `Enquiry`: no `leadId` (inbox → lead link); `id` vs `publicId` naming.
6. 409 duplicate lead: Problem should carry the existing lead id; exact `code` strings needed for CRM 403 (unverified vs not entitled), duplicate lead, stale version, invalid stage transition.

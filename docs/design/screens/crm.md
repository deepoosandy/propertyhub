# Screens: Broker CRM (360px first)

Flow: `flows/crm.md`. Tokens/components: `design-system.md`. Brokers use phones outdoors: big targets (≥44px, primary row actions 48px), high contrast, one-hand reach (primary actions bottom), no hover-only affordances.

## CRM shell and navigation
- **Phone:** inside `/crm/*` the bottom tab bar becomes the CRM bar: **Today · Leads · (+) Add · Visits · Me**. `(+)` is a raised primary circle 56px → `/crm/leads/new`. Header: `←`/logo (back to marketplace) · page title · search icon (Leads only).
- **Desktop (`lg`):** left rail 240px: Today · Leads · Visits · Enquiries received · (My listings, Subscription later). Content max 1200px. Header shows `CRM` link for BROKER users.
- **Stage badge** (feature component, text + colour, never colour alone):
  | Stage | Label | Style |
  |---|---|---|
  | NEW | New | `primary-50` bg, `primary-700` text |
  | CONTACTED | Contacted | `line-200` bg, `ink-700` text |
  | SITE_VISIT_SCHEDULED | Visit scheduled | `accent-50` bg, `accent-700` text |
  | NEGOTIATION | Negotiation | `primary-100` bg, `primary-900` text |
  | WON | Won | white bg, `line-200` border, `ink-900` text, ✓ icon `success-600` |
  | LOST | Lost | white bg, `line-200` border, `danger-600` text |
- **Source label:** Enquiry · Manual · Referral · Walk-in (text-caption, neutral Badge).
- **Follow-up time:** Asia/Kolkata. Overdue → `danger-600` "Overdue · Yesterday 5:00 PM"; today → "Today, 5:00 PM"; else "Fri, 4:30 PM" / "12 Dec". None → "No follow-up" `ink-500`.
- **Phone numbers** shown in full to the broker (`+91 98765 43210`), never masked.

## LeadRow (list item, used on Dashboard and Leads)
```
┌──────────────────────────────┐
│ Rahul Srivastava   [New]     │ text-title 1 line + StageBadge
│ +91 98765 43210 · Enquiry    │ text-meta
│ 3 BHK · Gomti Nagar · ₹95 L  │ requirement summary or last enquired property, 1 line
│ ⏰ Today, 5:00 PM            │ next follow-up (danger if overdue)
│ [📞 Call] [WhatsApp]      [›]│ 44px buttons; row tap → detail
└──────────────────────────────┘
```
Requirement summary: `{bedrooms} BHK {types} · {localities[0]} +n · ₹{budgetMin}–{budgetMax}` (L/Cr format). Missing parts are dropped.

## Dashboard "Today" `/crm`
```
┌──────────────────────────────┐
│ PropertyHub CRM        [🔔]  │
│ Good morning, Amit           │ text-display
├──────────────────────────────┤
│ ┌Overdue┐┌Due today┐┌Visits┐ │ count tiles 2×2 grid, tap → filtered list
│ │  3 ⚠  ││    4    ││today 1│ │ overdue tile: danger text when >0
│ └───────┘└─────────┘└──────┘ │
│ ┌New leads (7 days)┐┌Visits wk┐│ New leads → /crm/leads?sort=CREATED
│ │   12    ││       3        ││ (week = GET /crm/site-visits Mon–Sun)
│ └─────────┘└────────────────┘│
├──────────────────────────────┤
│ Overdue follow-ups (3)  All ›│ LeadRow ×3 max (followUpDue=OVERDUE, size 3)
├──────────────────────────────┤
│ Today's follow-ups (4)  All ›│ LeadRow ×3 max (followUpDue=TODAY)
├──────────────────────────────┤
│ Visits today                 │ VisitRow: 11:00 AM · Priya M. · 2 BHK Indira Nagar
│                              │  [Navigate*] [Call] [Done ▾]
├──────────────────────────────┤
│ Not contacted yet (12)  All ›│ LeadRow ×3 (stage=NEW, sort=CREATED)
├──────────────────────────────┤
│ Pipeline                     │ stage count chips: New 12 · Contacted 9 · …
│ (dashboard.stageCounts)      │ tap → /crm/leads?stage=
└──────────────────────────────┘
  Today · Leads · (+) · Visits · Me
```
*Navigate only if the property has an address/map link in the contract (not today) — omit for now.
Desktop: tiles in one row of 5; sections in two columns (Overdue + Today left, Visits + New right); Pipeline as a horizontal bar of stage counts.
Empty (all zero, no leads): EmptyState "You're all caught up" / "New enquiries on your listings show up here." + [Add lead].

## Leads list `/crm/leads`
```
┌──────────────────────────────┐
│ ← Leads                 [🔍] │ search expands: "Name or phone" (q, debounce 300ms)
│ All·New·Contacted·Visit·Neg… │ Tabs h-scroll (role=tablist) → stage
│ [Due ▾][Source ▾][City ▾]    │ Chip filters; Due = Overdue/Today/Upcoming
│ (Overdue ✕) (Clear)          │ active chips
│ 38 leads                     │ text-meta (PageMeta)
├──────────────────────────────┤
│ LeadRow                      │
│ LeadRow                      │ 20 per page
│ [ Load more ]                │ button, not infinite scroll
└──────────────────────────────┘
```
- Sort: API default `sort=NEXT_FOLLOW_UP` (overdue on top, none last); UI shows "Sorted by next follow-up".
- Due / Source / City filters are labelled selects (City lists the broker's `operatingCities`).
- **Desktop board (`lg`):** 6 columns (one `GET /crm/leads?stage=X&size=20` each), column header "New · 12", compact cards (name, phone, follow-up, Call/WA icons). Moving a lead: card button **Move ▾** opens the stage sheet (dialog: focus trap, Esc); no drag-and-drop (no approved DnD package). Lost opens the Lost-reason step. Toggle **Board / List** (list = table: Name · Phone · Stage · Source · Next follow-up · Last activity · Actions).

## Lead detail `/crm/leads/:id`
```
┌──────────────────────────────┐
│ ←  Rahul Srivastava    [⋮]   │ ⋮ = Edit lead
│ +91 98765 43210              │ tap-to-copy
│ [New ▾]  Enquiry · 2 days ago│ stage picker (bottom sheet list of stages)
├──────────────────────────────┤
│ ⏰ Next: Today, 5:00 PM       │ next pending follow-up card
│ "Call after office hours"    │
│ [✓ Done] [Reschedule] [✕]    │
│   or  [+ Schedule follow-up] │ when none
├──────────────────────────────┤
│ Requirement            Edit ›│ Buy · 2–3 BHK · Flat, House
│                              │ Gomti Nagar, Indira Nagar · ₹60 L–₹1 Cr
│                              │ empty → "Add what they're looking for"
├──────────────────────────────┤
│ Interested properties        │ mini PropertyCard (thumb 64px, price, title,
│ [img] ₹95 L 3 BHK Gomti Nagar│  "Enquired 2 days ago") from enquiries[].property
├──────────────────────────────┤
│ Site visits      [+ Schedule]│ VisitRow per visit: date · property · status
│ Sat 11:00 AM · 3 BHK Gomti   │ SCHEDULED: [Completed][No-show][⋯ Reschedule/Cancel]
├──────────────────────────────┤
│ Activity        [+ Note][📞+]│ "+📞" = log a call that happened outside the app
│ ● Today 10:12 Called         │ timeline newest first, icon per type:
│ ● Yesterday  Stage → Contacted│ NOTE, CALL, WHATSAPP, SMS, EMAIL, STAGE_CHANGE, VISIT
│ ● 2 Dec  Enquiry: "Is price  │ enquiries interleaved by createdAt (message quoted)
│   negotiable?"               │
│ Show older (n)               │ first 10, then expand (client-side; detail returns all)
└──────────────────────────────┘
│ [📞 Call] [WhatsApp] [⋯ More]│ sticky contact bar 56px + safe area (replaces CRM bar)
```
- **More** sheet (phone bar "⋯ More"; desktop "⋯" next to Call/WhatsApp): Add note or log a call · Schedule follow-up · Schedule visit · Change stage · Edit lead · Archive / Restore lead. Archive asks first: dialog "Archive this lead?" ("It leaves your lists, and its open follow-ups and scheduled visits are cancelled. The history is kept and you can restore it later.") [Keep] [Archive danger].
- **Timeline labels:** STAGE_CHANGE "Stage → X (reason)", CALL "Called", NOTE with `enquiryId` "Enquiry" (message quoted), FOLLOW_UP "Follow-up", VISIT "Site visit" (the activity payload does not say whether the item was created or updated, so the label stays neutral; its body, if any, shows the note).
- **Stage picker:** list of 6 stages with current ticked; selecting LOST opens **Lost reason** step (Reason select from the fixed codes, required; Note ≤500 optional; [Mark as lost] danger). WON → confirm "Mark this lead as won?". Others apply immediately (`PATCH {stage, version}`), toast "Stage updated."
- **"How did it go?" sheet** (after Call/WhatsApp return): title "Call with Rahul"; Textarea "Note (optional)"; checkbox "Mark as Contacted" (only when stage NEW); follow-up quick-pick chips; [Save] / [Skip]. Save posts a NOTE activity with the text (the CALL activity was already logged on tap), then PATCH/POST as chosen. Opens when the tab becomes visible again, or after 1.5 s if it never hid (desktop).
- **Desktop:** two columns: left 360px (contact, stage, next follow-up, requirement, interested properties); right (visits + activity timeline with inline note composer at top). Contact actions as buttons in the left header, no sticky bar.

## Add / edit lead `/crm/leads/new`, `/crm/leads/:id/edit`
```
┌──────────────────────────────┐
│ ✕  Add lead          [Save]  │
│ Name*          [___________] │ ≤100
│ Mobile*  +91   [__________]  │ PhoneInput (editable; duplicate → 409)
│ Email          [___________] │
│ Source   (Manual)(Referral)(Walk-in) │ Chip single-select, default Manual;
│                              │  edit: read-only text (incl. "Enquiry")
│ ── Requirement (optional) ── │
│ (Buy)(Rent)                  │ transactionType
│ Type  (Flat)(House)(Plot)…   │ propertyTypes multi (from contract enum)
│ BHK   (1)(2)(3)(4)(5)        │ bedrooms multi
│ Budget ₹[min ▾] – ₹[max ▾]   │ same budget steps as Search filters
│ Localities [Search locality…]│ autocomplete GET /cities/{city}/localities?q=,
│ (Gomti Nagar ✕)              │  city picker first (GET /cities; broker's cities)
│                              │
│ [        Save lead        ]  │ sticky bottom primary lg
└──────────────────────────────┘
```
City* select (broker's `operatingCities`). Localities: free text with datalist suggestions from `GET /cities/{city}/localities`. react-hook-form + zod mirrors contract limits only (lengths, 10-digit phone, email format). Edit sends `version`. Duplicate phone 409 → error under Mobile + "Open existing lead" link. Desktop: centred card 640px, requirement fields in 2 columns.

## Follow-up sheet (create / reschedule)
```
│ Schedule follow-up           │ BottomSheet (md+: modal 480px)
│ (Later today 6 PM)(Tomorrow 10 AM)
│ (In 3 days)(Next week)(Pick…)│ Pick… → native date + time inputs
│ Note  [_____________] 0/500  │
│ [ Schedule ]                 │
```
Complete: [✓ Done] → small sheet "Add a note (optional)" + [Mark done] → `PATCH {status: DONE, note}` → toast "Follow-up done." + prompt "Schedule the next one?" chips. Cancel: confirm "Cancel this follow-up?". Status labels: Pending · Done · Missed (danger) · Cancelled (ink-500, strikethrough time).

## Site visit sheets
- **Schedule:** date + time (native inputs), Property radio list (lead's enquired properties + "Other / not on PropertyHub"), Note ≤500, [Schedule visit].
- **Completed:** Outcome note (Textarea ≤1000), Rating "How interested was the buyer?" 1–5 radio stars (44px each, labelled "1 of 5"…, optional → `feedbackRating`) — [Save].
- **No-show:** confirm "Mark as no-show?" + optional note → `PATCH {status: NO_SHOW, outcomeNote}`.
- **Cancel:** confirm + optional reason in `outcomeNote`. **Reschedule:** date/time → `PATCH {scheduledAt}`.
- Status labels: Scheduled · Completed (✓ success-600 icon) · Cancelled · No-show (danger).

## Visits `/crm/visits`
```
│ ← Visits     [‹ This week ›] │ week navigator (Mon–Sun, Asia/Kolkata)
│ Today, Sat 6 Dec             │ sticky day headers; days without visits hidden
│ 11:00 AM Priya Mishra [Sched]│ VisitRow → tap opens lead detail
│  2 BHK · Indira Nagar        │ [Call] [Completed] [⋯]
```
Desktop: same agenda in two columns of day groups (a 7-column grid was too narrow for VisitRow actions).

## Unverified broker gate (any `/crm/*` 403, or BROKER without VERIFIED)
```
┌──────────────────────────────┐
│        [shield icon]         │
│ Get verified to use the CRM  │ text-display
│ Verified brokers get a free  │ text-body
│ lead pipeline, follow-up     │
│ reminders and site visit     │
│ planning.                    │
│ Status: Under review         │ Badge per status
│ [ primary CTA ]              │
│ Enquiries received ›         │ link to /me/enquiries/received (always available)
└──────────────────────────────┘
```
| Case | Title / status badge | Body addition | CTA |
|---|---|---|---|
| UNVERIFIED | "Get verified to use the CRM" / Not verified | "Complete your broker profile (agency, RERA number, cities) to request verification." | Complete broker profile |
| PENDING | "Your verification is under review" / Under review | "We're checking your broker details." (no review-time or notification promise) | — (only the inbox link) |
| REJECTED | "Get verified to use the CRM" / Not approved | "Your verification was not approved. Update your broker profile and try again." | Update broker profile |
| `CRM_ACCESS_DENIED`, user without BROKER role | "The CRM is for brokers" / — | "Brokers get a free lead pipeline, follow-up reminders and site visit planning. Register as a broker to use it." (replaces the shared intro line) | Become a broker |
| `CRM_ACCESS_DENIED`, user with BROKER role (e.g. not entitled) | "The CRM isn't available on your account right now" / — | "Your enquiries are still in the inbox below." | — |
CTAs link to `/account#broker` (Account page broker section; the profile edit form is not built yet).

## States summary
Loading = skeletons (no spinners). Errors = `ErrorState` with global copy (design-system §5) + flow codes (`flows/crm.md`). Mutations: button `loading`, success Toast, errors inline in the open sheet. All sheets: focus trapped, Esc/back closes, return focus to trigger.

## Accessibility
Stage = text + colour; overdue = text "Overdue" + colour; timeline is an ordered list with time in `<time>`; tabs use roving tabindex; star rating is a radio group; icon-only buttons have `aria-label` ("Call Rahul Srivastava").

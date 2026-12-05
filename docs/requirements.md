# PropertyHub — Requirements

Business requirements that change scope beyond the original blueprint are recorded here. Each entry separates what the product owner **confirmed** from what is still **open**. Do not build an open item until it is answered.

| ID | Requirement | Status | Added |
|---|---|---|---|
| REQ-001 | Home & construction service providers marketplace | Confirmed in principle; details open | 2026-12-04 |
| REQ-002 | Listing posting and moderation rules | Confirmed (broker plan contents open) | 2026-12-04 |
| REQ-003 | Broker CRM access and leads | Confirmed | 2026-12-05 |
| REQ-004 | Notifications at launch | Confirmed (SMS templates to register) | 2026-12-05 |

---

## REQ-004 Notifications at launch

### Confirmed (product owner, 2026-12-05)
1. **Channels:** SMS (MSG91, the provider already used for OTP) and in-app notifications (bell icon). Email, WhatsApp and push come later.
2. **New enquiry:** the poster gets an SMS and an in-app notification; the buyer gets an SMS confirmation (and in-app if logged in).
3. **Follow-up reminders (brokers):** in-app reminder when a follow-up becomes due, plus one morning summary at 08:00 IST of today's follow-ups and site visits.
4. SMS uses approved transactional templates (DLT registration in India); template ids are configuration, never hardcoded.

### Open
- SMS template texts and DLT registration (product owner/ops, before production).
- Whether reminders and the morning summary also go by SMS (cost) — in-app only for now.

---

## REQ-003 Broker CRM access and leads

### Confirmed (product owner, 2026-12-05)
1. **CRM access during launch:** every **VERIFIED** broker gets the full CRM (lead pipeline, activities, follow-ups, site visits, dashboard) free until plans are defined. Owners get a simple enquiry inbox (received enquiries), not the pipeline. Access is decided in one place (an entitlement check), so plans can restrict it later.
2. **Manual leads:** brokers can add leads by hand (sources `MANUAL`, `REFERRAL`, `WALK_IN`) besides leads created from enquiries. The rule "one live lead per contact phone per broker" applies to both.
3. Existing rules (architecture.md §3.4, database-design `crm`): an enquiry upserts the poster's lead for the buyer's phone; the same buyer phone may enquire about the same property at most once per 24 h; anonymous buyers verify their phone by OTP; pipeline `NEW → CONTACTED → SITE_VISIT_SCHEDULED → NEGOTIATION → WON | LOST`.

4. **Stage moves (decided 2026-12-05):** brokers can move a lead to any stage, forward or back, and reopen a WON or LOST lead. Every change is logged in the lead's activity timeline.
5. **Site visit moves the stage:** scheduling a visit moves a NEW or CONTACTED lead to SITE_VISIT_SCHEDULED automatically (never backwards from NEGOTIATION, WON or LOST), logged as a stage change.
6. **Lost reason:** marking a lead LOST requires a reason from a fixed list (Budget mismatch, Bought elsewhere, Not interested, Not reachable, Location mismatch, Other) plus an optional note. The list is configuration, not hardcoded.
7. **Archive, not delete:** brokers can archive a lead (soft delete). It leaves all lists, its history is kept, and a new enquiry from the same phone starts a fresh lead.
9. **Becoming a broker (product owner, 2026-12-05):** saving a broker profile makes the account a BROKER with verification PENDING. Posting listings (REQ-002 r2) and the CRM (rule 1) unlock only when an admin verifies the profile; until then the CRM shows "verification pending". While PENDING the user cannot post, submit or renew listings, even as an owner (existing live listings stay live). An admin REJECT removes the BROKER role: the user is a normal owner again and may re-apply by saving the broker profile.
8. **Orchestrator interpretations (2026-12-05):** every lead is city-aware (CLAUDE.md §6): a lead from an enquiry takes the listing's city; a manual lead must pick one of the broker's operating cities. A lead's phone can be edited (the one-live-lead-per-phone rule still applies). The unverified-broker screen does not promise a review time; it links to the Account page's broker profile.

### Open
- Plan limits for CRM (e.g. max leads) — with broker plan contents (milestone 7).

---

## REQ-002 Listing posting and moderation rules

### Confirmed (product owner, 2026-12-04; answers architecture.md §6 Q1–Q3)
1. **Every new listing is reviewed.** Submitting a listing moves it to `PENDING_REVIEW`; it becomes `ACTIVE` (public) only after a moderator/admin approves it. Applies to owners and brokers alike.
2. **Brokers must be verified before posting.** A broker cannot create or submit listings until an admin has verified their RERA number / ID document (`broker_profiles.verification_status = VERIFIED`).
3. **Owners get 1 free active listing.** More active listings need a paid plan.
4. **Edits to a live listing (decided 2026-12-04):** a price-only change stays live. Changing title, description, photos, property type, location (city/locality/address) or area sends the listing back to `PENDING_REVIEW`, hidden until a moderator approves it again. Interpretation (orchestrator, consistent with "price-only stays live"): **any** non-price change (incl. bedrooms, amenities, attributes) re-reviews; PAUSED listings follow the same rule; SUSPENDED/SOLD/RENTED/EXPIRED listings cannot be edited.

5. **Listing validity (decided 2026-12-04):** an approved listing stays live for **90 days** (`cities.listing_expiry_days`, per city; Lucknow and Balrampur both 90), then expires; the poster can renew it.
6. **Renew (decided 2026-12-04):** renewing an `EXPIRED` listing sends it back to `PENDING_REVIEW`; a moderator must approve it again (new 90-day period on approval). The owner free-listing limit applies, as for any submit.
7. **Local area units (decided 2026-12-04):** 1 bigha = 20 biswa; 1 biswa = 437 sq ft (so 1 bigha = 8,740 sq ft). Applies to Lucknow and Balrampur (`cities.bigha_in_sqft`, `biswa_in_sqft`); a new city can set its own values.
8. **No self-approval (decided 2026-12-04):** a moderator or admin cannot approve, reject, suspend or reinstate their own listing; a different moderator/admin must decide it.
9. **Reinstate (decided 2026-12-04):** reinstating a suspended listing restores the status it had before the suspension (PAUSED stays PAUSED, ACTIVE goes live), or EXPIRED if its validity has run out.

### Open
- What each broker plan includes, and what the paid owner plan costs/includes (milestone 7).

---

## REQ-001 Home & construction service providers

### Confirmed (product owner, 2026-12-04)

PropertyHub will onboard service providers who help users build, buy and register property, alongside the property marketplace. Provider categories:

| Category | Work they do |
|---|---|
| Architect | Design and plans for a home, house or building |
| Civil engineer | Structural design and construction supervision for a home or building |
| Building material supplier | Supplies construction materials |
| Advocate | Legal work for property registry |
| Plumber | Plumbing work |
| Electrician | Electrical work |
| Contractor | Full contracting work for a construction project |
| Labour | Labour work on site |

Existing platform rules that also apply here (CLAUDE.md §6):
- Providers are **city-aware**: a provider serves one or more cities, the same way brokers do. Lucknow and Balrampur are database records, not hardcoded values.
- Enquiries and reports involving providers are city-aware.
- Provider categories must be **data (database records)**, not hardcoded, so new categories can be added without code changes.

### Open questions (must be answered before design and build)

1. **Onboarding and verification:** do providers sign up themselves or are they added by admin? What proof is required per category (e.g. Bar Council enrolment for advocates, COA registration for architects, licence for electricians, GST for suppliers)? Is moderation approval required before a profile goes live?
2. **Business model:** free listing, subscription plans (like brokers), lead-based pricing, or commission? Do plans differ by category?
3. **User journey:** how do users find providers: a separate "Services" section, or suggestions inside the property journey (e.g. an advocate offered on a property's details page, an architect offered on a plot)?
4. **Contact flow:** same as property enquiries (call / WhatsApp / enquiry form into a CRM), or a booking or quote-request flow?
5. **Provider tools:** do providers get a CRM like brokers (leads, follow-ups, site visits), or only a profile and an enquiry inbox?
6. **Profile content:** which fields per category: experience, portfolio photos, rates, service areas (localities), languages, ratings and reviews?
7. **Material suppliers:** a profile only, or a product/price catalogue? (A catalogue with ordering is a much larger feature: inventory, delivery, payments.)
8. **Labour:** individuals or labour contractors/agencies? Daily-wage listings? Any compliance requirements?
9. **Ratings and reviews:** in scope? Who can review (only users with a recorded enquiry)?
10. **Priority:** where does this sit in the roadmap (CLAUDE.md §9): after Broker CRM, after Admin portal, or in a later phase?

### Proposed architecture (pending answers above)

- New backend module **`provider`** in the modular monolith (no microservice), owning e.g. `provider_categories`, `provider_profiles`, `provider_cities`, `provider_media`. Reuses `identity` (a new `PROVIDER` role), `location` (cities/localities), `media` (portfolio photos), `moderation` (profile verification), `notification`, and, depending on Q2 and Q5, `subscription` and `crm`.
- Web: a public "Services" area (`/{city}/services/{category}`) and a provider dashboard; both lazy-loaded like `/crm` and `/admin`.
- API: contract-first additions to `docs/api-contract.yaml` once the open questions are answered.

Database design, API contract and screens will be written after the open questions are answered.

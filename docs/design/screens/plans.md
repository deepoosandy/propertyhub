# Screens: Plans and pricing (REQ-005, 360px first)

Tokens/components: `design-system.md`. Contract: `GET /plans`, `GET /me/subscription`, `GET /admin/plans`, `PUT /admin/plans/{code}`. All prices, limits and names come from the API (data, not code); the UI only formats them. **No payments yet:** every paid item shows a disabled `Coming soon` button; checkout is never called.

## Formatting
- Prices: `pricePaise / 100` as whole rupees, Indian grouping: `₹999`, `₹2,499`; `₹0` → **Free**. Always followed by `+ 18% GST` (text-meta `ink-500`) on paid items.
- Broker term prices (display only, rounded to the rupee): quarterly = monthly × 3 × (100 − quarterlyDiscountPct)%, yearly = monthly × 12 × (100 − yearlyDiscountPct)%. Shown as `₹2,697 / quarter · save 10%`; hidden when the plan is free or the discount is 0.
- Limits: absent → **Unlimited**; `maxOperatingCities` absent → **All cities**.
- Add-on duration: `durationDays` → "Lasts 90 days". Known add-ons may add one copy line keyed by code (OWNER_FEATURED: "Your listing at the top of its city's search"); price, duration and limits still come from the API.
- Units: broker plans `₹999 / month`; add-ons `₹299 per listing`; free plans show **Free** (no price, no GST line).
- Feature lines (from plan data, in this order): `{n} active listing(s)` · owner plans `Live for {durationDays} days` · broker plans `{n} city/cities` or `All cities` · CRM plans `CRM with {n} open leads` / `CRM with unlimited open leads` · `Reminders in-app` / `Reminders in-app and by SMS` · `08:00 daily summary by SMS` · `{n} featured listing(s) a month` · broker plans `Verified badge` · `Priority in the review queue`. Add-ons: `+{n} active listing(s)`, then the copy line, then `Lasts {n} days`.

## Public pricing `/pricing`
```
┌──────────────────────────────┐
│ Plans & pricing              │ text-display
│ Simple prices. Owners post   │ text-meta ink-500
│ their first property free.   │
│ [ Owners ][ Brokers ]        │ Tabs (?for=broker → Brokers, else Owners); tabs aria-controls the tabpanel
├──────────────────────────────┤
│ ┌ Free ───────────────────┐  │ PlanCard (white, line-200, radius md)
│ │ Free                    │  │ text-price
│ │ ✓ 1 active listing      │  │ feature list, ✓ success-600
│ │ ✓ Live for 90 days      │  │
│ │ [ Post property free ]  │  │ primary → /post-property
│ └─────────────────────────┘  │
│ ┌ Extra listing  Add-on ──┐  │ ADD_ON cards
│ │ ₹299 per listing        │  │
│ │ + 18% GST               │  │
│ │ ✓ +1 active listing     │  │
│ │ ✓ Lasts 90 days         │  │
│ │ [ Coming soon ](disabled)│ │
│ └─────────────────────────┘  │
│ ┌ Featured boost  Add-on ─┐  │ ✓ Your listing at the top of its city's search ✓ Lasts 15 days
└──────────────────────────────┘
Prices exclude 18% GST. Online payment is coming soon.   (footnote, both tabs)
Brokers tab:
│ ★ Verified brokers get Pro free during launch │ coral-tint banner (accent-50, ink-900)
│ ┌ Starter ┐ ┌ Pro ┐ ┌ Business ┐            │ stacked on phone, 3 columns md+
│ ₹999 / month                                │
│ + 18% GST                                   │
│ ₹2,697 / quarter · save 10%                 │
│ ₹9,590 / year · save 20%                    │
│ ✓ 25 active listings ✓ 3 cities ✓ CRM with unlimited open leads
│ ✓ Reminders in-app and by SMS ✓ 08:00 daily summary by SMS ✓ 2 featured listings a month
│ ✓ Verified badge ✓ Priority in the review queue (Business)
│ [ Coming soon ] (paid) · [ Get started ] → /account#broker (free) │
```
- Desktop (`md`+): cards in a 3-column grid, max width 1100.
- States: loading = 3 card skeletons; error = ErrorState + Retry; empty tab = EmptyState "No plans on offer right now".
- No "Popular" badge: which plan to highlight would be a business rule, so none is shown until the API provides it.
- Links to `/pricing`: desktop header nav "Pricing", My plan card, listing limit message.

## My plan card (Account page `/account`)
```
┌ My plan ──────────────── [Free] ┐  source badge: Free | Launch offer
│ Pro                              │ text-title
│ Free until 31 Mar 2027           │ only when endsAt present (formatDate)
│ Active listings      3 / 25      │ bar: primary-600 fill on line-200 track
│ ▓▓▓░░░░░░░░░░░░░░░░              │ ≥100% → danger-600 fill
│ Open leads        12 · Unlimited │ unlimited → no bar, text "Unlimited"
│ See plans and prices ›           │ → /pricing
└──────────────────────────────────┘
```
- Open leads row only when `plan.crmEnabled`. Bars use `role="progressbar"` with `aria-valuenow/max` and a text label.
- Loading: skeleton block; error: inline text + Retry (the rest of the page still works).
- Usage stays fresh: listing submit/renew/status/delete and CRM lead changes refetch `/me/subscription`.

## Limit messages
| Code | Where | Copy |
|---|---|---|
| `LISTING_LIMIT_REACHED` (409, `limit`) | Post property submit, My listings (submit/renew/resume) | "You've reached your plan's limit of {limit} active listings." + link **See plans** → `/pricing` |
| `LEAD_LIMIT_REACHED` (409, `limit`) | CRM Add lead | "Your plan allows {limit} open leads. Close or archive some, or upgrade." + link **See plans** → `/pricing?for=broker` |
`{limit}` = 1 → singular ("…limit of 1 active listing."). Missing `limit` → "You've reached your plan's limit of active listings." / "Your plan allows only a limited number of open leads. Close or archive some, or upgrade." Shown as `role="alert"`, `danger-600` text, link `primary-600` underlined, 44px tap height.

## Admin plan editor `/admin/plans` (ADMIN only, admin nav "Plans")
```
┌ Plans ───────────────────────┐
│ Owners                       │ grouped by audience, sortOrder
│ Free · OWNER_FREE    ₹0  [Edit]
│ Extra listing · add-on ₹299 [Edit]
│ Brokers                      │
│ Pro · BROKER_PRO ₹999/mo [Inactive] [Edit]
└──────────────────────────────┘
Edit (panel below the list on phone, beside it md+):
│ Name [Pro            ]       │
│ Price per month (₹, excl. GST) [999] │ add-ons: "Price per purchase (₹, excl. GST)"; ₹ → paise ×100; 0 to ₹10,00,000 (typo guard) → "Price can be at most ₹10,00,000"
│ Quarterly discount % [10]  Yearly discount % [20] │ 0–90
│ Active listings [25] ☐ Unlimited │ checked → field disabled, sent absent
│ Operating cities [3] ☐ Unlimited │
│ Open leads [  ] ☑ Unlimited      │
│ Featured listings a month [2]    │
│ ◉ CRM ◉ SMS reminders ◉ Daily summary SMS ◉ Priority review ◉ Active (shown on the pricing page) (Switches)
│ [ Save plan ]                    │
```
- Read-only facts shown above the form: code, audience, kind, durationDays.
- Errors: `VERSION_CONFLICT` → "Someone else changed this plan. We've loaded the latest version; check it and save again." (refetch, form resets). `PLAN_NOT_FOUND` → "This plan no longer exists." `VALIDATION_FAILED` → field sentences. Success → toast "Plan saved."
- Non-admin → existing RequireRole guard (no-permission page).

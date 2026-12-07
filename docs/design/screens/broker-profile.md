# Screen: Broker profile on Account (REQ-003 r9, REQ-002 r2; 360px first)

Tokens/components: `design-system.md`. Contract: `PUT /me/broker-profile` (BrokerProfileInput → BrokerProfile), `GET /me` (`roles`, `brokerProfile`), `GET /cities` (active cities). Section `#broker` on `/account`, linked from CRM gates and `/pricing`. The API decides the verification status; the UI only shows what it returns.

## States (from `GET /me`)
| State | When | Shows |
|---|---|---|
| No profile | `brokerProfile` absent | Intro + `Become a broker` (primary) |
| PENDING | status PENDING | Badge **Under review**, summary, "We'll let you know when an admin has checked your profile. Until then you can't post or renew listings; your live listings stay live." + `Edit broker profile` (secondary) |
| VERIFIED | status VERIFIED | Badge **Verified** (success), summary, `Edit broker profile` |
| REJECTED | status REJECTED | Badge **Not approved**, summary, "Your broker profile was not approved. Update it and save to apply again." + `Update and re-apply` (primary) |
| UNVERIFIED | status UNVERIFIED | Badge **Not verified**, summary, `Complete broker profile` (primary) |

Summary = agency name (semibold), operating city names (`Lucknow · Balrampur`), RERA number if present. `/account#broker` (first load, after the login redirect, or an in-app link) scrolls the section into view and focuses its heading; in No profile / UNVERIFIED / REJECTED it also opens the form. The login redirect keeps the hash (`next` = path + search + hash).

## Form (inline in the section, replaces the summary)
```
┌──────────────────────────────┐
│ Broker profile               │ text-title
│ Cities you work in *         │ fieldset legend
│ (Lucknow✓)(Balrampur)        │ Chip toggles (aria-pressed), from GET /cities, wrap
│ Pick at least one city.      │ error text danger-600
│ Agency name                  │ Input, max 150
│ RERA number                  │ Input, max 50, hint "If you have one"
│ Office address               │ Textarea, max 300
│ Years of experience          │ Input inputmode=numeric, whole number ≥ 0 (no upper cap)
│ About you                    │ Textarea, max 1000
│                     12/1000  │ visual counter; screen readers hear "n characters left" only within 50 of the limit
│ [ Save broker profile ]      │ primary (loading keeps width)
│ [ Cancel ]                   │ ghost (only when a profile exists)
└──────────────────────────────┘
```
- Desktop (`sm+`): same single column inside the `max-w-2xl` account column; buttons side by side.
- Cities: loading → 2 chip Skeletons; error → "Couldn't load cities." + `Retry`; empty → "No cities are open yet." (Save disabled).
- New profile pre-selects the user's `preferredCity` if it is an active city.

## Confirm step (Sheet, title "Apply as a broker?")
Shown before saving when the account is not yet a broker: no profile, no BROKER role, or status UNVERIFIED / REJECTED (the API re-queues these to PENDING). Not shown when editing a PENDING or VERIFIED profile (the API keeps the status).
> Your account becomes a broker account pending verification. Until an admin verifies you, you can't post or renew listings (your live listings stay live).

Buttons: `Yes, apply` (primary) · `Cancel` (ghost).

## After save
- Toast/status from the **returned** `verificationStatus`: PENDING → "Broker profile saved. It's under review now."; VERIFIED → "Broker profile saved."; other → "Broker profile saved."
- If that `/me` refetch fails the save still counts as done (message shown); `/me` is retried quietly in the background.
- Refetch `GET /me` (header CRM link, gates) and invalidate `['me','subscription']` (My plan) and `['crm']` (gates).

## Errors (Problem `code` → message)
| Code | Where | Message |
|---|---|---|
| `VALIDATION_FAILED` | inline per `errors[].field` (`operatingCities[n]` → cities) | global field sentences (`shared/lib/errors`) |
| `UNKNOWN_CITY` | cities field | "One of these cities isn't available any more. Pick again." |
| `VALIDATION_FAILED` on a field the form doesn't show | form alert | the field sentences, joined |
| others | form alert | global copy (design-system §5) |

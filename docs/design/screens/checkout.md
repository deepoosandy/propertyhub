# Screens: Buying plans and add-ons (REQ-005 r1, r3, r4, r7, r8; 360px first)

Contract: `POST /subscriptions/checkout`, `POST /subscriptions/checkout/{paymentId}/confirm`, `GET /subscriptions/payments/{paymentId}` (status poll), `POST /dev/payments/{paymentId}/simulate` (local only), `POST /me/properties/{id}/feature`, `GET /me/subscription`, `GET /me/properties?status=ACTIVE`. Confirm, simulate and the poll return `PaymentResult` (`paymentStatus` PENDING | PAID | REFUND_DUE | FAILED + `subscription`); the result screen follows `paymentStatus`. Tokens: `design-system.md`. No GST anywhere; the server's `Checkout.amountPaise` is the price of record.

## Flow
1. **Entry points:** pricing card **Buy** · My plan **Renew** · My listings **Feature** (owners: buy boost; brokers: use allowance).
2. **Configure** (purchase sheet): plan → billing period; Featured boost → which live listing (skipped when started from a listing).
3. **Continue** → `POST /subscriptions/checkout` → **Review**: server amount and credit (bonusDays only comes with `ACTIVATED`).
   - `ACTIVATED` (credit covers the price): nothing to pay, go straight to **Success**.
4. **Pay ₹X** → Razorpay Checkout (script `checkout.razorpay.com/v1/checkout.js` loaded lazily, on this tap only) → handler → `confirm` → **Success**.
   - `gatewayKey === 'rzp_test_fake'` (local/demo): no script; a **Test payment (local only)** panel with **Pay** / **Fail** calls `simulate`, then `/me/subscription` is refetched.
5. After any success: refetch `['me','subscription']`, `['plans']`, search results, my listings, listing details.

## CTA rules on pricing cards (display only; the server enforces audience → 403 PLAN_NOT_AVAILABLE)
| Card | Logged out | Verified broker | Other users (owners, pending/unverified brokers) |
|---|---|---|---|
| Owner add-on (paid) | **Buy** → login, back to `/pricing` | text "For owner accounts" (no button) | **Buy** |
| Broker plan (paid) | **Buy** → login, back to `/pricing?for=broker` | **Buy** | **Get verified first** → `/account#broker` |
| Free plans | unchanged (plans.md) | | |

## Purchase sheet (Sheet: bottom sheet on phone, 480px modal md+)
```
┌ Buy Pro ──────────────────── ✕ ┐
│ Billing period                 │ radiogroup, 44px rows
│ ◉ 1 month          ₹999        │ display totals: price × months − discount
│ ○ 3 months         ₹2,697      │   "save 10%" when discount > 0
│   save 10%                     │
│ ○ 12 months        ₹9,590      │
│   save 20%                     │
│ No auto-renew. We remind you   │ text-meta ink-500
│ 3 days before it ends.         │
├────────────────────────────────┤
│ [ Continue ]                   │ primary, block
└────────────────────────────────┘
Featured boost (owner), configure step:
│ Which listing?                 │ radiogroup of ACTIVE listings (title · locality)
│ ◉ 2 BHK flat in Gomti Nagar    │ none → "You have no live listings to feature." + Post property link
│ [ Continue ] (disabled until picked)
Extra listing: no options; "Adds 1 active listing for 90 days." then Continue.
```
Review (from the Checkout response):
```
│ Pro · 3 months          ₹2,697 │ price before credit = amount + credit
│ Credit for unused days −₹400   │ only when creditPaise > 0 (success-600)
│ To pay                  ₹2,297 │ text-price
│ [ Pay ₹2,297 ]                 │ primary; loading while Razorpay opens / confirm runs
│ Prices include all charges.    │
```
Test payment (gatewayKey `rzp_test_fake`, replaces the Pay button after it is tapped):
```
│ ┌ Test payment (local only) ─┐ │ border accent-500, accent-50 bg
│ │ No money is taken.         │ │
│ │ [ Pay ]   [ Fail ]         │ │ primary / secondary
│ └────────────────────────────┘ │
```
Razorpay options: `key`=gatewayKey, `order_id`=gatewayOrderId, `amount`=amountPaise, `currency`, `name`=APP_NAME, `description`=plan name, `prefill.contact`=user phone, `theme.color` #14305a (primary-600). Payment ids and signatures are never logged.
- **No SRI:** Razorpay serves one versionless, changing script, so a Subresource Integrity hash is impossible; it is loaded only on Pay, from the fixed URL.
- **CSP needed in production (Nginx):** `script-src https://checkout.razorpay.com`; `frame-src https://api.razorpay.com https://checkout.razorpay.com`.

## Result states (inside the sheet)
Sheet title on success: "Payment successful"; for `ACTIVATED` "Done, nothing to pay".
| State | Copy | Actions |
|---|---|---|
| `PAID` → Success, plan now running | "You're on {plan} until {endsAt}." (+ "Includes {n} bonus days." when bonusDays > 0) | Done |
| Success, lower plan bought (effective plan differs, no credit) | "{plan} is paid. It starts when your current plan ends on {endsAt}." | Done |
| Success, extra listing | "Extra listing added. You can now have {maxActiveListings} active listings." | Done |
| Success, featured boost | "Your listing is featured for {durationDays} days." | Done |
| Confirm failed or `PENDING` | "Payment received — confirming…" + "We couldn't confirm it yet. Don't pay again: retry the confirmation, or check My plan in a few minutes." | **Retry confirmation** (confirm only, when the Razorpay result is at hand; the paid order is never reopened) · Close. `GET /subscriptions/payments/{paymentId}` is polled every 2 s, at most 5 times; stops on PAID / REFUND_DUE / FAILED (shown as here), on close or unmount. Works for boosts too |
| Dismissed, or `FAILED` | "Payment not completed. No money was taken; if it was, it comes back automatically." (role=alert) | **Try again** (reopens the same order) · Close |
| `REFUND_DUE` | "Your payment for {plan} couldn't be applied. We'll refund it within 7 days." (role=alert) | Close |
| Error | Problem code → message below | Retry / Close |

While a checkout, confirm or simulate call is running the sheet cannot be closed (Esc, ✕ and Close are ignored/disabled).

## Renew (My plan card)
Shown when `source = PAID` and `endsAt` is at most 3 days away (REQ-005 r7 reminder window): **Renew** opens the purchase sheet for the same plan (same plan extends from its end, r8).
After it ended (`source` not PAID and `lastPaid` present, i.e. ended within 30 days): accent-50 box "Your {plan name} plan ended on {endedAt}." + **Renew {plan}** → purchase sheet for `lastPaid.planCode` with the period picker. Plan not on offer any more (not in `GET /plans`) → "Your paid plan ended on {date}." without Renew.

## Feature a listing (My listings, ACTIVE rows)
- **Owners:** **Feature** → purchase sheet for the Featured boost add-on with that listing preselected (configure step skipped).
- **Verified brokers whose plan has `featuredPerMonth > 0`**, row not already featured: **Feature (uses allowance)** with the hint "{left} of {featuredPerMonth} featurings left this month" (left = featuredPerMonth − `usage.featuredThisMonth`, display only). 0 left → button disabled, hint "You've used this month's featured listings ({n}). Upgrade for more." + **See plans**. Tap → `POST /me/properties/{id}/feature` → status line "Featured until {featuredUntil}. {usedThisMonth} of {featuredPerMonth} used this month." The server still decides (FEATURED_LIMIT_REACHED shows the same copy). Brokers are never offered the paid boost.
- Featured rows (owner or broker) show "★ Featured until {d MMM}" (Badge tone `featured`, own line under the price, `featuredUntil` in Asia/Kolkata) and no Feature action. Search cards keep the plain `★ Featured` badge on the photo (the end date means nothing to buyers and would crowd the photo).

## Error codes → copy
| Code | Copy |
|---|---|
| PLAN_NOT_AVAILABLE | "This plan isn't available for your account." |
| PLAN_NOT_PURCHASABLE | "This plan is free; there is nothing to buy." |
| PLAN_NOT_FOUND | "This plan is no longer on offer." |
| LISTING_NOT_FOUND | "This listing no longer exists." |
| LISTING_NOT_ACTIVE | "Only a live listing can be featured." |
| ALREADY_FEATURED | "This listing is already featured." |
| FEATURED_LIMIT_REACHED | "You've used this month's featured listings ({featuredPerMonth}). Upgrade for more." + **See plans** |
| PAYMENT_GATEWAY_UNAVAILABLE | "Payments are not available right now. Nothing was charged; please try again in a few minutes." |
| PAYMENT_SIGNATURE_INVALID | "We couldn't verify this payment. If money was taken it will be refunded; please contact support." |
| PAYMENT_NOT_FOUND | "We couldn't find this payment. Please start again." |
| RATE_LIMITED | "Too many attempts. Please wait a minute and try again." |
| Script fails to load | "Couldn't open the payment window. Check your connection and try again." |

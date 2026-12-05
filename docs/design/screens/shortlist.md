# Screen: Saved properties `/shortlist` (360px first)

Contract: `GET /me/shortlist` (newest saved first, non-active listings stay with their status), `PUT|DELETE /me/shortlist/{id}`; `isShortlisted` on search/details for logged-in callers.

```
Saved properties
3 saved
┌ PropertyCard (no heart) ──────────┐
│ photo  [Sold]  ← non-active: card 60% opacity + greyscale, dark status label
│ ₹45 L · title · meta              │
└───────────────────────────────────┘
Remove                               ← ghost button, 44px
…
[← Previous] Page 1 of 2 [Next →]
```
Desktop: 2–3 column grid like search.

Status labels: SOLD "Sold", RENTED "Rented out", EXPIRED "Listing expired", PAUSED "Temporarily unavailable", PENDING_REVIEW "Being updated", others "No longer available".

## Save toggle (search cards + details)
- Card: 44px round white heart button top-right of the photo (transaction badge moves bottom-left); filled coral when saved. Only on ACTIVE listings.
- Details: "♡ Save" / "♥ Saved" outline button next to the title.
- `aria-pressed`, label "Save property" / "Remove from saved". Anonymous tap → `/login?next=<current>`.
- Header: desktop "♡ Saved n" link; phone bottom tab "Saved" with coral count badge (count = `totalItems` of `size=1`).

## States
loading 3 card skeletons · empty "No saved properties yet" + Browse properties · error ErrorState + Retry · anonymous "Log in to see your saved properties" + Login.
Errors: SHORTLIST_FULL "Your saved list is full. Remove a few properties to save new ones." · LISTING_NOT_FOUND "This property is no longer available to save."

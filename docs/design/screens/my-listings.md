# Screen: My listings `/account/listings` (360px first)

Contract: `GET /me/properties?status`, `POST /properties/{id}/submit`, `POST /properties/{id}/status {PAUSE|RESUME|MARK_SOLD|MARK_RENTED|RENEW}`, `DELETE /properties/{id}`.
Rejection reason/note and expiry date are only on `PropertyDetail`, so rows of REJECTED / ACTIVE / PAUSED / EXPIRED listings read the (cached) detail — see contract request in the T-010 report.

```
My listings                 [+ Post property]
All │ Live │ Under review │ Drafts │ Rejected │ Paused │ Expired   (scrollable tabs)
(status line after an action, e.g. "Sent for review. We usually check listings within a day.")
┌───────────────────────────────────┐
│ photo                             │
│ Two bedroom flat …      [Rejected]│  ← status chip
│ ₹45 L · 2 BHK Apartment · Aashiana │
│ ┌ Not approved: Poor or missing photos ┐
│ │ “Photos are blurry; …”               │
│ │ Fix the details and resubmit.        │
│ └──────────────────────────────────────┘
│ [Edit & resubmit] [Resubmit] [Delete]│
└───────────────────────────────────┘
```

| Status | Chip | Extra line | Actions |
|---|---|---|---|
| DRAFT | Draft (grey) | — | Edit · Submit for review · Delete |
| PENDING_REVIEW | Under review (coral tint) | "Our team is reviewing this listing." | Edit |
| ACTIVE | Live (green) | "Live until 20 Feb 2027" | View · Edit · Pause · Mark sold/rented |
| PAUSED | Paused | "Live until …" | Edit · Resume · Mark sold/rented |
| REJECTED | Rejected (red) | reason + note box | Edit & resubmit · Resubmit · Delete |
| EXPIRED | Expired | "Expired on 1 Dec 2026. Renew to send it for review again." | Renew (not editable: 409 LISTING_NOT_EDITABLE) |
| SUSPENDED | Suspended (red) | "Hidden by our team. Contact support for details." | — |
| SOLD / RENTED | Sold / Rented | — | — |

Confirm (native) before Delete, Mark sold, Mark rented. Success lines: Renew "Renewal sent for review. It goes live again once approved."; Pause/Resume/Sold/Rented/Delete short confirmations.
Errors: LISTING_LIMIT_REACHED "You've reached the free listing limit for owners…", BROKER_NOT_VERIFIED "Your broker profile is awaiting verification…", INVALID_STATUS_TRANSITION, VERSION_CONFLICT (see `features/listings/post/api.ts`).

## Post-property wizard deltas
- Editing a REJECTED listing shows the same reason box under the title; final button "Resubmit for review".
- After submit: "Sent for review 🎉" success state with Go to My listings / Post another.
- Photos: JPG, PNG, WebP only (HEIC → 415 MEDIA_UNSUPPORTED_TYPE); per-file errors from MEDIA_* codes.

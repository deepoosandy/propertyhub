# Screens: Admin moderation (360px first)

## Review queue `/admin/moderation`
```
┌ PropertyHub            Admin (A) ┐
│ Listing review │ Broker verif. │ Cities   ← sub-nav (underlined active)
│ Listing review                     │
│ Oldest submitted first…            │
│ [Status ▾ Pending review]          │
│ [City ▾ All cities]                │
│ 3 listings                         │
│ ┌────┐ 2 BHK apartment near …  [Pending review]
│ │img │ ₹36.5 L · 2 BHK Apartment   │
│ └────┘ Jankipuram, Lucknow · Owner │
│ …                                  │
│ [← Previous] Page 1 of 2 [Next →]  │
└────────────────────────────────────┘
```
Desktop: max-w 5xl, status + city side by side. Rows are links (44px+ targets).

## Review detail `/admin/moderation/:id`
```
← Back to queue
[Pending review] Version 3
3 BHK villa … (h1)
2 BHK Apartment · Jankipuram, Lucknow
(REJECTED only: red note "Not approved: reason" + “note”)
Photos (4)  2-col grid, Cover badge, tap = large in new tab; none → "No photos uploaded."
Details     2-col dl: type, price(+negotiable), area, location, address, landmark,
            pincode, bedrooms, bathrooms, floor, furnishing, facing, possession,
            available from, ownership, maintenance, deposit, amenities, published, expires
Description
Posted by   name · Owner/Broker, Verified / Not verified, agency
┌ sticky bar above tab bar ─────────┐
│ [ Approve ]        [ Reject ]     │   (Suspend / Reinstate per status)
└───────────────────────────────────┘
```
Desktop: action buttons inline after the content.

## Decision dialog (Sheet: bottom on phone, modal on desktop)
```
Reject listing                      ✕
The poster sees the reason and your note…
Reason   [Choose a reason ▾]   ← REJECT / SUSPEND only; error "Choose a reason"
Note to the poster (optional)
[                              ] 0/1000
(alert area: Problem code copy)
[ Cancel ]            [ Reject ]   ← danger for Reject/Suspend, primary for Approve/Reinstate
```
409 VERSION_CONFLICT: footer becomes a single **Reload listing** button (refetches detail, closes dialog).

## Broker verification `/admin/brokers` (ADMIN)
```
Broker verification
Pending broker profiles, oldest first…
┌────────────────────────────────────┐
│ Vikas Mishra              [Pending]│
│ +9198… · joined 27 Nov 2026         │
│ Agency / RERA / Office / Cities /  │
│ Experience (dl), bio               │
│ [ Verify ] [ Reject ]              │
└────────────────────────────────────┘
```
Reject → Sheet "Reject broker profile": Reason input (required, ≤ 50, counter), Cancel / Reject.
Success: status line "Verified {name}." / "Rejected {name}."; card leaves the queue.

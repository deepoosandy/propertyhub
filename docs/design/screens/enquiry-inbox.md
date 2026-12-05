# Screens: Enquiry inbox — received (owner) and sent (buyer) (360px first)

Flow: `flows/crm.md` (owner and buyer steps). Tokens: `design-system.md`. Both pages need login (401 → OTP login sheet, then return).
Entry points: Account page cards "Enquiries received" / "Enquiries sent"; notification deep link (ENQUIRY → Sent); CRM rail. On phone the normal bottom bar (Home · Search · Saved · Post · Me) stays, Me highlighted.
Page switcher at top: Tabs **Received · Sent** (role=tablist, each its own route).

## Enquiries received `/me/enquiries/received`
API `GET /me/enquiries/received?page&size=20` → `EnquiryPage` (newest first, ordering by the API).
```
┌──────────────────────────────┐
│ ← Enquiries                  │
│  Received | Sent             │ Tabs
│ 14 enquiries                 │ text-meta (PageMeta)
├──────────────────────────────┤
│ ┌──────────────────────────┐ │ EnquiryCard (received)
│ │ Rahul Srivastava  2h ago │ │ buyerName text-title · relative time
│ │ +91 98765 43210          │ │ buyerPhone (visible to poster)
│ │ "Is the price negotiable?│ │ message, 3 lines then "More"
│ │  Can I visit Sunday?"    │ │
│ │ ─────────────────────────│ │
│ │ [img] ₹95 L · 3 BHK Flat │ │ property: thumb 56px, price, title,
│ │       Gomti Nagar        │ │  locality; tap → listing details
│ │ via Enquiry form         │ │ channel: Enquiry form / Call click / WhatsApp click
│ │ [📞 Call] [WhatsApp]     │ │ 44px; tel:+91… / wa.me/91… prefilled
│ └──────────────────────────┘ │  "Hi {buyerName}, regarding your enquiry for {title} on PropertyHub."
│ [ Load more ]                │
└──────────────────────────────┘
```
- VERIFIED broker (BROKER role + `verificationStatus = VERIFIED`): card shows **Open lead ›** → `/crm/leads/:leadId` (`Enquiry.leadId`) and a banner "Manage these in your CRM ›" at the top. Owners and unverified brokers see neither.
- Property no longer active (`property.status` ≠ ACTIVE): neutral Badge "Sold" / "Rented" / "Expired" next to the price; contact buttons stay (the buyer can still be called).
- Channel CALL_CLICK / WHATSAPP_CLICK with no message: body reads "Tapped Call on your listing" / "Tapped WhatsApp on your listing".
- Desktop (`md+`): max width 800px, card becomes a row: buyer block (240px) · message · property block · actions on the right.

## Enquiries sent `/me/enquiries/sent`
API `GET /me/enquiries/sent?page&size=20`.
```
┌──────────────────────────────┐
│  Received | Sent             │
├──────────────────────────────┤
│ ┌──────────────────────────┐ │ EnquiryCard (sent)
│ │ [ image 16:9 lazy ]      │ │ property.coverImageUrl (placeholder if none)
│ │ ₹62 L · 2 BHK Apartment  │ │ text-price + title
│ │ Indira Nagar, Lucknow    │ │ locality, city
│ │ You enquired 3 days ago  │ │ text-meta
│ │ "I'm interested in this…"│ │ your message, 2 lines
│ │ [ View property ]        │ │ secondary → details page (Call/WhatsApp there,
│ └──────────────────────────┘ │  through the normal contact flow)
└──────────────────────────────┘
```
- Inactive listing: banner on image "No longer available" and button "See similar in {locality}" (→ search) instead of View property.
- Poster name is not in `Enquiry`/`PropertySummary`; copy avoids it.
- Desktop: 2-column card grid (same as search results).

## States
| Page | Loading | Empty | Error |
|---|---|---|---|
| Received | 4 card skeletons | "No enquiries yet" / "When someone enquires about your listing, it shows up here." + [Post property FREE] (always: the inbox does not load the user's listings, so it cannot tell) | ErrorState + Retry; load-more inline retry |
| Sent | 3 card skeletons | "You haven't enquired about any property yet." + [Search properties] (preferred city) | same |
Both: 401 → login sheet; network → global offline copy.

## Accessibility
Each card is an `<article>` labelled by buyer name (received) or property title (sent); time in `<time datetime>`; Call/WhatsApp buttons labelled "Call Rahul Srivastava" / "WhatsApp Rahul Srivastava".

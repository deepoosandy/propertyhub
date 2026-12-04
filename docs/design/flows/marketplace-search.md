# Flow: Browse → Search → Details → Enquire (buyer / tenant)

**Goal:** a visitor finds a listing in their city and contacts the poster in ≤ 4 taps from Home.
**Roles:** anonymous visitor, logged-in user. **Screens:** `screens/marketplace-search.md`.

## Routes (web)
| Route | Screen | API |
|---|---|---|
| `/` | Home | `GET /cities` |
| `/{city}` | City landing = Search preset to city | `GET /properties?city=` |
| `/{city}/search?…` | Search results | `GET /properties` (filters in URL query, shareable) |
| `/{city}/{locality}/property/{slug}-{publicId}` | Property details | `GET /properties/{publicId}` |

## Steps
1. **Home** — city picker shows `GET /cities` (active, DB-driven; Lucknow & Balrampur at launch). Last chosen city remembered locally (city slug only). Search box: locality autocomplete `GET /cities/{city}/localities?q=` (debounce 300ms, min 1 char). Buy / Rent toggle → `transactionType`.
2. **Search results** — list of `PropertyCard`, 20 per page (`size` ≤ 50), infinite "Load more" button (not auto-scroll, saves data).
   - Filters (bottom sheet on mobile, left panel on `lg`): Buy/Rent, property types (multi), budget min/max, BHK (1,2,3,4+), area sqft min/max, furnishing, posted by Owner/Broker, localities (multi).
   - Sort: Relevance (default), Newest, Price low→high, Price high→low.
   - Active filters shown as removable chips + "Clear all"; result count from `PageMeta`.
   - Featured listings show the Featured badge; ordering is decided by the API, not the UI.
3. **Property details** — gallery (swipe, `large` urls, `thumb` strip), price, title, area, BHK, locality/city, key details, amenities, description, poster block (name, Owner/Broker, Verified badge, agency).
   - Contact actions always visible (sticky bar on mobile, side card on `md+`): **Call**, **WhatsApp**, **Enquire**.
4. **Call / WhatsApp** — requires login. If logged out → login sheet (OTP), then continue. `POST /properties/{id}/contact` → returns phone; Call opens `tel:`, WhatsApp opens `https://wa.me/91{phone}` with prefilled text "Hi, I'm interested in {title} on PropertyHub". Send `channel` CALL_CLICK / WHATSAPP_CLICK as the API defines (contact endpoint already logs CALL_CLICK).
5. **Enquire** — sheet/modal form: name, phone (+91), message (prefilled "I'm interested in this property. Please share details."), max 1000 chars.
   - Logged in: name/phone prefilled from profile, submit directly.
   - Anonymous: on submit, OTP sent to phone → `OtpInput` → `POST /properties/{id}/enquiries` with `otpChallengeId` + `otpCode`.
   - Success: sheet shows "Enquiry sent. {Poster name} will contact you soon." + Call/WhatsApp still available.

## States
| Screen | Loading | Empty | Error | Other |
|---|---|---|---|---|
| Home | city chips skeleton | no active cities → "We're not live here yet" | ErrorState + Retry | — |
| Search | 4 card skeletons; filter changes keep old list dimmed | "No properties match these filters" + "Clear filters" / "Remove last filter" | ErrorState + Retry; load-more failure shows inline retry | invalid city slug (404) → "City not available" + city picker |
| Details | image + text skeleton | — | 404 → "This listing is no longer available" + "See similar in {locality}" link to search | status SOLD/RENTED/EXPIRED shown as banner, contact actions disabled |
| Enquire | button loading | — | field errors inline; 429 → global copy | OTP wrong/expired → inline under OtpInput |
| Contact | button loading | — | 401 → login sheet; 429 → global copy | — |

## Error codes (flow-specific; confirm exact `code` strings in the contract)
| Situation | Message |
|---|---|
| OTP invalid | "That code is incorrect. Check the SMS and try again." |
| OTP expired | "The code expired. Tap Resend to get a new one." |
| Duplicate enquiry | "You've already enquired about this property. The poster has your details." |
| Listing not active | "This listing is no longer accepting enquiries." |

## SEO
- Details and city pages: unique `<title>` "{BHK} {type} for {Sale/Rent} in {locality}, {city} – {price}", canonical URL per route table.

## Open questions
1. Is login mandatory for Call/WhatsApp? Contract says logged-in for `/contact` — confirm this is intended (it adds friction vs. enquiry form which allows OTP-only).
2. Duplicate-enquiry and OTP error `code` strings are not listed in the contract — need exact codes.
3. Shortlist (heart on card) — in this slice or the next?
4. BHK filter: contract `bedrooms` takes exact values, so the UI offers 1–5 BHK (not "4+"). Should the API support a "4 or more" option?

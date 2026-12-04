# Screens: Marketplace browse & enquire (360px first)

Flow: `flows/marketplace-search.md`. Tokens: `design-system.md`.

## Home `/`
```
┌──────────────────────────────┐
│ ☰  PropertyHub      [Login]  │ header 56px
├──────────────────────────────┤
│ Find your next home in       │ text-display
│ [ Lucknow ▾ ]                │ city picker (GET /cities)
│ ┌ Buy ┐┌ Rent ┐              │ segmented toggle
│ ┌──────────────────────────┐ │
│ │🔍 Search locality…       │ │ autocomplete (localities?q=)
│ └──────────────────────────┘ │
│ [      Search      ]         │ primary lg
├──────────────────────────────┤
│ Popular in Lucknow           │ locality chips (first 8 of
│ (Gomti Nagar)(Hazratganj)…   │  GET /cities/{c}/localities)
├──────────────────────────────┤
│ Browse by type               │ chips → search w/ propertyTypes
│ (Flat)(House)(Plot)(Shop)    │
├──────────────────────────────┤
│ [ Post property – Free ]     │ secondary → post wizard (later slice)
└──────────────────────────────┘
```
Desktop: hero row with picker + toggle + search inline; chips below in two columns.

## Search results `/{city}/search`
```
┌──────────────────────────────┐
│ ← Lucknow · Buy        [🔍]  │
│ [⚙ Filters (3)] [⇅ Relevance]│ sticky 48px
│ (2 BHK ✕)(₹40L–80L ✕)(Clear) │ active filter chips, h-scroll
│ 128 properties               │ text-meta
├──────────────────────────────┤
│ ┌──────────────────────────┐ │ PropertyCard
│ │ [  image 16:9  ] ★Feat.  │ │ coverImageUrl, lazy
│ │ ₹62 L                    │ │ text-price
│ │ 2 BHK Apartment          │ │ text-title, 1 line
│ │ Gomti Nagar, Lucknow     │ │ text-meta
│ │ 1,150 sq ft · Owner      │ │ area · posterType
│ │ Posted 3 days ago        │ │
│ └──────────────────────────┘ │
│ …                            │
│ [   Load more   ]            │ secondary; hidden on last page
└──────────────────────────────┘
```
Filters bottom sheet (mobile): Buy/Rent · Type chips · Budget min/max selects (L/Cr steps) · BHK chips 1 2 3 4+ · Area min/max · Furnishing · Posted by · Localities multi-select with search · footer `[Clear] [Show 128 results]`.
Desktop `lg`: filters as 280px left panel, 2-column card grid; `xl` 3 columns. Sort as dropdown.

## Property details `/{city}/{locality}/property/{slug}-{id}`
```
┌──────────────────────────────┐
│ ←                    [Share] │
│ [   gallery  1/12  swipe   ] │ 4:3, large url, thumbs below
│ ₹62 L  Negotiable            │
│ 2 BHK Apartment for Sale     │
│ Gomti Nagar, Lucknow         │
├──────────────────────────────┤
│ 1,150 sq ft │ 2 Bath │ Semi  │ key facts grid (3 col)
│ Floor 4/10  │ East   │ Ready │
├──────────────────────────────┤
│ Amenities (Lift)(Parking)…   │ show 6, "+4 more"
│ About this property          │ description, clamp 5 lines + "Read more"
├──────────────────────────────┤
│ Posted by Ramesh K. · Broker │ poster block
│ ✔ Verified · Agency name     │
├──────────────────────────────┤
│[📞 Call][WhatsApp][Enquire]  │ StickyContactBar 64px, safe-area
└──────────────────────────────┘
```
Desktop: gallery left (60%), right column sticky card with price, facts, poster and the three contact buttons.
Status SOLD/RENTED/EXPIRED → grey banner under gallery, contact bar disabled.

## Enquire sheet
```
┌──────────────────────────────┐
│ Enquire about this property ✕│
│ Name  [                    ] │
│ Phone [+91|               ]  │
│ Message                      │
│ [I'm interested in this …  ] │ 1000 max, counter
│ [      Send enquiry      ]   │
├── after submit (anonymous) ──┤
│ Enter the code sent to       │
│ +91 98xxxxxx10  (Change)     │
│ [ ][ ][ ][ ][ ][ ]           │ OtpInput
│ Resend in 0:30               │
│ [        Verify & send     ] │
├── success ───────────────────┤
│ ✔ Enquiry sent               │
│ Ramesh K. will contact you   │
│ soon. [Call] [WhatsApp]      │
└──────────────────────────────┘
```
Desktop: centered modal 480px.

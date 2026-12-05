# PropertyHub Design System (v0.1 — proposed)

Shared by web (Tailwind theme) and mobile (RN theme object). Token names are the contract; values are proposals until brand is approved (see Open questions).

## 1. Principles
- Mobile-first: design at 360px, enhance at 768px (`md`) and 1024px (`lg`).
- Fast on low-end Android / 3G: no hero videos, lazy images, skeletons not spinners.
- Contact is always one tap away: Call · WhatsApp · Enquire.
- WCAG AA contrast, 44×44px min touch target, visible focus ring.

## 2. Tokens

### Color — palette "Plum & Coral" (confirmed 2026-12-03)
| Token | Value | Use |
|---|---|---|
| `primary-50` | `#FAEEF4` | Selected tab/chip background, hover tint |
| `primary-100` | `#F3D9E6` | Subtle fills |
| `primary-500` | `#A8457F` | Gradient end on primary buttons and hero |
| `primary-600` | `#7A2E5C` | Primary buttons, links, active tab/filter, focus ring |
| `primary-700` | `#5E2347` | Pressed / selected text |
| `primary-900` | `#3D1630` | Hero gradient start |
| `accent-50` | `#FFF1EF` | Accent tint |
| `accent-500` | `#FF6B5B` | Coral: Featured badge, FREE tag, hero glow (dark text only) |
| `accent-700` | `#C2410C` | Coral-family colour when white text is needed |
| `success-600` | `#16A34A` | Verified broker, success toast |
| `whatsapp-600` | `#15803D` | WhatsApp button (always green, independent of palette) |
| `danger-600` | `#B42318` | Errors, destructive (deeper than coral so errors never look like accents) |
| `ink-900` | `#2A0F1F` | Headings, price |
| `ink-700` | `#4A3A44` | Body text |
| `ink-500` | `#6E5F68` | Secondary text, meta |
| `line-200` | `#ECE4E8` | Borders, dividers |
| `surface-50` | `#FCF9FA` | Page background |
| `white` | `#FFFFFF` | Cards, sheets |

Contrast (WCAG AA): white on primary-600 8.9:1, white on primary-500 5.5:1, ink-900 on coral 6.3:1, ink-500 on white 6.0:1.

### Interaction
- Primary button: plum gradient (600→500), lifts 1px with plum glow (`shadow-glow`) on hover, scales to 97% when pressed.
- Secondary / chips / tabs: hover turns border/text plum; selected = `primary-50` tint + plum text (tabs also underline).
- Cards: lift 4px with plum border and soft shadow on hover; photo zooms slightly.

### Typography
Font: system stack (`Inter` optional later) — zero download cost; Devanagari falls back to `Noto Sans Devanagari`.

| Token | Size / line | Weight | Use |
|---|---|---|---|
| `text-display` | 24/32 (md: 32/40) | 700 | Page title |
| `text-title` | 18/26 | 600 | Card/section title |
| `text-price` | 20/28 | 700 | Price on card & details |
| `text-body` | 16/24 | 400 | Body (never below 16 on inputs — avoids iOS zoom) |
| `text-meta` | 14/20 | 400 | Area, locality, dates |
| `text-caption` | 12/16 | 500 | Badges |

### Spacing, radius, elevation
- Spacing scale 4px: `1`=4 `2`=8 `3`=12 `4`=16 `6`=24 `8`=32. Page gutter 16 (md: 24).
- Radius: `sm` 6 (chips, inputs), `md` 10 (cards, buttons), `lg` 16 (sheets, modals), `full` (avatars, pills).
- Shadow: `card` = 0 1 2 rgba(0,0,0,.06); `sheet` = 0 -4 16 rgba(0,0,0,.12). No other shadows.

## 3. Formatting (shared/lib, identical on web & mobile)
- Price sale: `₹45 L`, `₹1.25 Cr`, under 1 L → `₹85,000` (Indian grouping). Rent: `₹18,000/month`. Negotiable → meta "Negotiable".
- Area: value + unit as entered, sqft equivalent in meta when unit ≠ SQFT: `2 Bigha · ≈ 54,450 sq ft` (conversion from city record, never hardcoded).
- Bedrooms: `3 BHK`; plots/commercial omit.
- Dates: Asia/Kolkata, relative under 7 days (`Posted 3 days ago`), else `12 Nov 2026`.

## 4. Components (shared/ui — no business logic)
| Component | Variants / notes |
|---|---|
| `Button` | primary, secondary (outline), ghost, danger, whatsapp; sizes md(44) lg(52); `loading` state keeps width |
| `IconButton` | 44×44, requires `aria-label` |
| `Input`, `Textarea`, `Select` | label always visible, helper/error text below, error border `danger-600` |
| `PhoneInput` | fixed `+91` prefix, 10 digits, numeric keypad |
| `OtpInput` | 6 boxes, autofill `one-time-code`, resend timer |
| `Chip` | filter toggle; selected = `primary-50` bg + `primary-600` border |
| `Badge` | featured (accent), verified (success), poster type (neutral) |
| `Card` | white, `md` radius, `card` shadow |
| `PropertyCard` | see screens/marketplace-search.md |
| `BottomSheet` | mobile filters/sort; on `md+` becomes side panel / dropdown |
| `Skeleton` | card, line, image shapes |
| `EmptyState` | icon, title, one-line hint, optional action |
| `ErrorState` | message from Problem `code`, Retry button |
| `Toast` | success / error, auto-dismiss 4s, `aria-live=polite` |
| `Tabs` | underlined tab row (role=tablist, arrow keys); Buy · Rent · Commercial · Plot on Home and Search |
| `StickyContactBar` | mobile bottom bar on details: Call · WhatsApp · Enquire |

## 4a. Navigation
- **Desktop header:** logo · Buy · Rent · Commercial · Sell — `Post property FREE` · `Login`.
- **Phone:** header = logo + Login; bottom tab bar (56px + safe area): Home · Search · Saved · Post · Me. Hidden on property details (its contact bar takes the bottom).
- Search tabs are filter presets: Buy = SALE, Rent = RENT, Commercial = Shop/Office/Warehouse/Showroom, Plot = SALE + Plot/Agricultural land.
- Not-yet-built targets show a "coming soon" page. Saved shows a coral count badge when logged in (screens/shortlist.md).
- **CRM area `/crm/*`** (BROKER users): header gets a `CRM` link + left rail (desktop); on phone the bottom bar becomes Today · Leads · (+) Add · Visits · Me (lead detail: sticky Call · WhatsApp · More instead). See `screens/crm.md`.
- **Notification bell** (signed-in users): header icon button with coral unread badge (`aria-label` "Notifications, n unread"); dropdown (latest 10, Mark all read, See all → `/notifications`), Esc / outside click closes.

## 5. Global error copy (Problem `code` → message)
| Code / status | Message |
|---|---|
| network failure | "You're offline or the network is slow. Check your connection and retry." |
| 401 | "Please log in to continue." → opens login |
| 403 | "You don't have access to this." |
| 404 | "This page or listing no longer exists." |
| 429 | "Too many attempts. Please wait a minute and try again." |
| 5xx / unknown | "Something went wrong on our side. Please try again." |
Feature-specific codes are listed in each flow file.

## Open questions
1. Brand: product name/logo final? (palette confirmed: Plum & Coral)
2. Language: English only at launch, or English + Hindi toggle?

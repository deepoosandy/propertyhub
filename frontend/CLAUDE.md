# Frontend — PropertyHub Web

React · TypeScript (strict) · Vite · Tailwind CSS. One web app with three areas:

1. **Public marketplace** — home, city/locality pages, search, property details, post-property, account.
2. **Broker CRM** (`/crm/*`, role BROKER) — leads, follow-ups, site visits, my listings, subscription.
3. **Admin console** (`/admin/*`, roles MODERATOR/ADMIN) — moderation queue, reports, users, plans.

Areas are code-split by route so public pages never load CRM/admin code.

## Structure (feature-sliced)

```
src/
├── app/            # bootstrap: providers, router, error boundary, layouts
├── features/       # one folder per domain feature, mirrors backend modules
│   ├── auth/       #   components/, hooks/, api.ts, routes.tsx, types.ts
│   ├── locations/
│   ├── listings/
│   ├── search/
│   ├── crm/
│   ├── subscription/
│   └── admin/
├── shared/
│   ├── api/        # http client, auth interceptor, generated/ (OpenAPI types — do not edit)
│   ├── ui/         # design-system primitives (Button, Input, Modal…) — no business logic
│   ├── lib/        # formatting (INR, area units, dates in Asia/Kolkata), utils
│   └── config/     # env access (import.meta.env.VITE_*)
└── main.tsx
```

Rules:
- A feature may import from `shared/*` and from another feature **only via its `index.ts`** public exports.
- `shared/` never imports from `features/`.
- API types are **generated** from `../docs/api-contract.yaml` into `src/shared/api/generated/`. Never hand-write DTO types.

## Standards

- TypeScript `strict: true`, no `any` (use `unknown` + narrowing). Function components + hooks only.
- Server state via a query cache library; local UI state via React state. No global store unless justified.
- Forms: schema-validated; error messages map backend Problem Details `code` → user text.
- Tailwind only for styling; design tokens (colors, spacing, fonts) in `tailwind` theme config. No inline style objects except dynamic values.
- Accessibility: semantic HTML, labelled inputs, keyboard navigable, color contrast AA.
- Mobile-first responsive layouts — most users are on phones.
- Formatting helpers: prices as `₹1.25 Cr` / `₹45 L` / `₹18,000/month`; areas with unit.
- Auth: access token kept in memory; refresh token handling per `docs/architecture.md` (ADR-006). Never put tokens in `localStorage`.
- SEO for public pages: unique `<title>`/meta per route, canonical URLs `/{city}/{locality}/property/{slug}-{publicId}`, see ADR-008 on prerendering.

## Dependencies

Approved baseline (installed): react-router, a query cache (TanStack Query), form + schema validation (react-hook-form + zod), openapi-typescript. Anything else needs a justification.

## Testing

- Vitest + React Testing Library for components/hooks; MSW for API mocking.
- Playwright for a few critical end-to-end flows (search → details → enquiry; login; post property). `@playwright/test` is installed but there is **no e2e suite or config yet**.

## Commands

```
npm run dev          # Vite dev server, proxies /api → backend
npm run build        # type-check + production build
npm run lint
npm run test
npm run gen:api      # regenerate types from docs/api-contract.yaml
```

## Tooling notes

- TypeScript pinned to 5.9: `openapi-typescript` does not support TS 7 yet. Lint is `oxlint` (Vite template default).
- **Production (Cloudflare Pages, `docs/deploy.md`):** `VITE_API_BASE_URL=https://api.<domain>/api/v1` (default `/api/v1` same-origin). `public/_redirects` = SPA fallback; `public/_headers` = CSP and security headers, `__API_ORIGIN__` filled in at build by `build/pagesHeaders.ts` (vite plugin `pages-headers`). New third-party origins (scripts, frames, images) must be added to that CSP.
- **API modes** (`src/shared/config/env.ts`; values in `.env.development`, no secrets):
  - *Real backend (dev default):* `VITE_USE_MOCKS=false`, `VITE_MOCK_UNBUILT=true`. Vite proxies `/api` and `/media` (image URLs are relative in the backend's local profile) to :8080. MSW (`src/mocks/unbuilt.ts`) serves **only** endpoints the backend lacks (contact reveal) and passes everything else through; any bearer token counts as logged in there. The OTP is the backend's dev code; UI copy never shows a code.
  - *Full mock:* `VITE_USE_MOCKS=true npm run dev` (or edit `.env.development`): all of `src/mocks/handlers.ts`, no backend. OTP `123456`; `+919999900000` = ADMIN, `+919999900001` = MODERATOR, `+919999900002` = VERIFIED BROKER (CRM mocks), `+919876543210` owns a seeded rejected + expired listing.
  - Tests always run full mock (`vite.config.ts` test env) via `msw/node`; `src/test/setup.ts` resets mock state after each test.
  - When the backend builds an endpoint, move its handler from `unbuilt.ts` into `handlers.ts`.
- Search and details routes are lazy-loaded; keep new areas (`/crm`, `/admin`) lazy too.
- **Keep mocks in sync:** every endpoint added to or changed in `docs/api-contract.yaml` gets `npm run gen:api` plus a matching MSW handler in `src/mocks/` in the same change. Mocks never invent fields the contract lacks.
- **Images:** marketing photos live in `src/assets/` (hero, property-type tiles) and are served locally; never hotlink. Use only photos we own or that have a free commercial licence (e.g. Unsplash), and never copy assets or branding from competitors (99acres, MagicBricks, …): layout inspiration only. Listing photos come from the API, not `src/assets/`.

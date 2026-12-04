# Mobile — PropertyHub App

React Native · Expo (managed workflow, EAS Build) · TypeScript (strict) · Expo Router (file-based routing).

One app, role-aware experiences:
- **Buyer/tenant** — browse by city/locality, search & filters, shortlist, enquire/call/WhatsApp, saved searches.
- **Owner** — post and manage own listings (camera/gallery upload), view enquiries.
- **Broker** — CRM on the go: leads, follow-up reminders (local notifications), site visits, quick call/WhatsApp logging.

Built in milestone 8, after web and backend APIs are stable. Same API (`/api/v1`), same contract.

**Status: not scaffolded yet** (this file is the only thing in `mobile/`). Do not scaffold until the user starts milestone 8.

## Structure

```
app/                   # Expo Router routes
├── (public)/          # browse, search, property/[id]
├── (auth)/            # login (phone OTP)
├── (owner)/           # my listings, post property
└── (broker)/          # crm/leads, crm/visits
src/
├── features/          # same feature split as web: auth, listings, search, crm, …
├── shared/
│   ├── api/           # http client; generated/ types from ../docs/api-contract.yaml (do not edit)
│   ├── ui/            # primitives
│   └── lib/           # INR/area/date formatting (keep logic identical to web)
```

## Standards

- TypeScript strict, no `any`. Function components + hooks.
- Tokens in `expo-secure-store` only (never AsyncStorage).
- Images: compress/resize on device before upload (max ~1600px long edge); upload with retry; show progress.
- Design for low-end Android and patchy 3G/4G: paginated lists, cached images, skeleton loaders, offline-tolerant reads.
- Permissions (camera, location, notifications) requested in context, with explanation, never at launch.
- Deep links: `propertyhub://property/{publicId}` and https universal links matching web URLs.
- Use Expo SDK modules before adding third-party native modules; any native module needs approval.
- Android first (dominant in target market), iOS supported.

## Testing

- Jest (jest-expo) + React Native Testing Library. E2E (Maestro) for login and post-property flows later.

## Commands (once scaffolded)

```
npx expo start
npm run lint
npm run test
npm run gen:api
```

---
paths:
  - "backend/src/**"
  - "frontend/src/**"
  - "mobile/**"
  - "infra/**"
---

# Security (applies to all application code)

- Secrets only via environment variables; never in code, yml defaults, tests (except clearly test-only keys) or commits. `infra/.env` stays untracked.
- Every endpoint: authentication rule in security config, role + **ownership** check in the service, `jakarta.validation` on inputs, Problem Details errors without stack traces or internals.
- Never log OTPs, tokens, passwords or full phone numbers (use `PhoneMasking`).
- Uploads: size limit, content-based type check, strip metadata, no path built from user input.
- Web: access token in memory only (never `localStorage`); mobile: `expo-secure-store` only.
- Rate-limit abuse-prone endpoints (OTP, enquiries, uploads, contact reveal).

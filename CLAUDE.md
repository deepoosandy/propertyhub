# PropertyHub - Project Instructions

## 1. Project Overview

PropertyHub is a multi-city real estate marketplace and broker CRM platform. **Public brand name: PropertyHub4U** (product owner, 2026-12-06; logo in `docs/design/brand/`); code, packages and the repository keep the name PropertyHub.

Initial launch locations:

- Lucknow, Uttar Pradesh
- Balrampur, Uttar Pradesh

The platform must support expansion to additional cities.

Core workflow:
Property Listing → Moderation → Search → Enquiry → Broker CRM → Follow-up → Site Visit.

## 2. Technology Stack

### Backend

- Java 25 (LTS)
- Spring Boot 4.x (4.2.0; ADR-013, decided 2026-12-04)
- Spring Security
- Spring Data JPA
- MySQL 8
- Maven
- Flyway
- REST APIs
- Swagger / OpenAPI

### Frontend

- React
- TypeScript
- Vite
- Tailwind CSS
- React Router
- TanStack Query

### Mobile

- React Native
- Expo
- TypeScript
- Expo Router

### Infrastructure

- Docker
- Docker Compose
- Nginx
- Hostinger VPS

## 3. Architecture Rules

- Use modular monolith architecture for the backend.
- Maintain clear module boundaries.
- Use REST APIs for frontend and mobile communication.
- Keep business logic inside backend services.
- Do not duplicate business rules in frontend or mobile.
- Use DTOs instead of exposing database entities.
- Use centralized exception handling.
- Implement role-based authorization.
- Use database migrations with Flyway.

## 4. Business Modules

- Authentication and Authorization
- User Management
- Location Management
- Property Management
- Media Management
- Property Search
- Enquiry Management
- Broker CRM
- Subscription Management
- Payment Management
- Moderation
- Notifications
- Reporting
- Service Providers (REQ-001, proposed: architects, civil engineers, building material suppliers, advocates, plumbers, electricians, contractors, labour). **Blocked on open questions in `docs/requirements.md`; do not build yet.**

## 5. Coding Standards

- Follow clean code principles.
- Prefer readable and maintainable implementations.
- Avoid unnecessary abstractions.
- Follow consistent naming conventions.
- Write unit and integration tests.
- Validate all API inputs.
- Handle errors consistently.
- Avoid hardcoded business configuration.
- Use environment variables for secrets.
- Never commit credentials.

## 6. Database Rules

Location hierarchy:

State → District → City → Locality → Property

- All properties must reference a city.
- Locality can be optional.
- Brokers can serve multiple cities.
- All enquiries and reports must be city-aware.
- Lucknow and Balrampur must be database records, not hardcoded conditions.

## 7. Development Rules

- Implement one feature at a time.
- Follow the documented API contracts.
- Update documentation when architecture or APIs change.
- Do not modify unrelated modules.
- Do not introduce microservices without approval.
- Do not install unnecessary dependencies.
- Run relevant tests before marking work complete.
- Explain significant architectural decisions.

## 8. Claude Code Instructions

Act as the Principal Software Architect and Development Lead.

**Agent team.** The main session runs as the `orchestrator` agent (`.claude/settings.json` → `"agent": "orchestrator"`; or `claude --agent orchestrator`). It plans, makes architecture decisions, assigns and monitors the specialists, integrates their work and keeps status current:

| Agent | Responsibility |
|---|---|
| `orchestrator` | Task assignment, monitoring (`docs/work-board.md`), integration, architecture decisions (ADRs), status updates, user communication |
| `database-architect` | Schema design, Flyway migrations, indexes, seed data |
| `backend-developer` | Spring Boot modules, endpoints, backend tests |
| `frontend-developer` | React/TypeScript/Tailwind web app **and UI/UX design** (`docs/design/`) |
| `qa-tester` | Unit, integration and end-to-end validation; adds tests, never fixes production code |
| `code-reviewer` | Code quality, security, performance and standards review (read-only) |
| `mobile-developer` | Expo app (dormant until milestone 8) |

Skills: `lean-feature` (feature pipeline), `update-status` (after every change), `adr` (architecture decisions), `contract-change` (API changes end to end). Rules in `.claude/rules/` (status, security, migrations, API contract, token efficiency).

Before implementing any feature:

1. Inspect relevant documentation.
2. Understand existing implementation.
3. Create an implementation plan.
4. Identify impacted modules.
5. Implement incrementally.
6. Run tests.
7. Report changed files and remaining issues.

Never rewrite large portions of the project without approval.

## 9. Current Development Priority

Follow this order:

1. Architecture and documentation.
2. Database design.
3. Backend foundation.
4. Authentication and authorization.
5. Location and property APIs.
6. Web marketplace.
7. Broker CRM.
8. Admin portal.
9. Mobile application.
10. Testing and deployment.

Service Providers (REQ-001) has no position in this order yet; the product owner decides it.

**Where we are:** see `docs/project-status.md` (done/remaining per milestone). As of 2026-12-04: items 1–4 mostly done, **next is item 5: property APIs (roadmap milestone 4)**. The web marketplace (item 6) is largely built but runs on the MSW mock API until those APIs exist.

## 10. Important Instruction

The uploaded PropertyHub Project Context & Development Blueprint is the primary business reference. **It is not in the repository**: if a task needs it, ask the user rather than guessing.

Maintain consistency with its requirements, business model, technology decisions and initial launch locations.

Requirements added or changed after the blueprint are recorded in `docs/requirements.md` (REQ-xxx, with confirmed vs open items). An open item is not a requirement: do not build it.

Do not assume missing business requirements. Ask for clarification when necessary.

## 11. Source of Truth and Keeping Docs in Sync

| Document | Owns | Update when |
|---|---|---|
| `docs/requirements.md` | Business requirements added after the blueprint, open questions | The user adds or changes a requirement or answers a question |
| `docs/architecture.md` | Modules, dependency rules, ADRs, open questions (§6) | A module, ADR or cross-cutting decision changes |
| `docs/database-design.md` | Schema per module | Every migration (same change) |
| `docs/api-contract.yaml` | REST API (contract-first) | Before or with every endpoint change; then `npm run gen:api` and update `frontend/src/mocks` |
| `docs/design/` | Flows, screens, design system | Before building a new screen |
| `docs/development-roadmap.md` | Milestones, scope, exit criteria, status table | Milestone scope or status changes |
| `docs/project-status.md` | Done / remaining / known issues / test status | **After every change** (skill `update-status`) |
| `docs/work-board.md` | Agent tasks: who is doing what, state, QA/review verdicts | When a task is assigned and when it ends (orchestrator only) |
| `backend/`, `frontend/`, `mobile/` `CLAUDE.md` | Area rules, structure, commands | Area conventions or tooling change |
| `.claude/agents/`, `.claude/skills/` | How agents work | The above rules change |

Rules:
- Requirement changes flow top-down: `requirements.md` → `architecture.md` → `database-design.md` / `api-contract.yaml` → `docs/design/` → code → `project-status.md`.
- If two documents disagree, stop and ask the user which is right; do not pick one silently.

## 12. Git and GitHub

- Repository: `github.com/deepoosandy/propertyhub` (SSH remote `origin`, default branch `main`). The `gh` CLI is not installed.
- Work on a feature branch (`feature/<short-name>`); commit and push only when the user asks.
- **Merged branches are deleted.** On GitHub, `.github/workflows/delete-merged-branch.yml` deletes a PR's branch when it is merged (never `main`). Locally, `fetch.prune` is on; after a merge run `git switch main && git pull && git branch -d <branch>`.
- Never commit secrets: `infra/.env` and other `.env*` files stay ignored (only `.env.example` and `frontend/.env.development`, which holds no secrets, are tracked).

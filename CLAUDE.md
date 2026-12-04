# PropertyHub - Project Instructions

## 1. Project Overview

PropertyHub is a multi-city real estate marketplace and broker CRM platform.

Initial launch locations:

- Lucknow, Uttar Pradesh
- Balrampur, Uttar Pradesh

The platform must support expansion to additional cities.

Core workflow:
Property Listing → Moderation → Search → Enquiry → Broker CRM → Follow-up → Site Visit.

## 2. Technology Stack

### Backend

- Java 25 (LTS)
- Spring Boot 3.x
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

## 10. Important Instruction

The uploaded PropertyHub Project Context & Development Blueprint is the primary business reference.

Maintain consistency with its requirements, business model, technology decisions and initial launch locations.

Do not assume missing business requirements. Ask for clarification when necessary.

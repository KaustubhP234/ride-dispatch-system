# Ride Dispatch System

A full-stack ride dispatch platform — riders request trips, drivers accept and complete them, and admins monitor operations through a dashboard. Built with a Spring Boot REST API and an Angular single-page frontend.

> Submission: CredX Hiring Hackathon — Round 2

---

## Table of Contents

- [Overview](#overview)
- [Features](#features)
- [Architecture](#architecture)
- [Folder Structure](#folder-structure)
- [Technology Stack](#technology-stack)
- [Installation](#installation)
- [Configuration](#configuration)
- [API Overview](#api-overview)
- [Security](#security)
- [Performance](#performance)
- [Testing](#testing)
- [Deployment](#deployment)
- [Future Improvements](#future-improvements)
- [License](#license)
- [Contributors](#contributors)

---

## Overview

Ride Dispatch System models the core workflow of an on-demand ride-hailing platform:

- **Riders** register, request trips, track status, and leave reviews after a completed ride.
- **Drivers** manage availability, receive and respond to incoming trip requests, and update their live location.
- **Admins** get a dashboard with aggregate stats and analytics across drivers and trips.

The backend exposes a stateless, JWT-secured REST API. The frontend is a standalone-component Angular application consuming that API.

## Features

**Authentication & Authorization**
- JWT-based login/register with role-based access control (Rider / Driver / Admin)
- Route guards on the frontend (`auth`, `guest`, `role`) mirroring backend role checks

**Trip Lifecycle**
- Trip request, fare estimation, driver matching, acceptance, cancellation, and completion
- Full trip status history tracked per trip (`TripStatusHistory`)
- Configurable fare model (base fare, per-km rate, per-minute rate, surge multiplier)

**Driver Management**
- Driver profile and availability management
- Live location updates and nearby-driver lookup (`GeoUtils`)
- Incoming ride request handling on the frontend

**Reviews**
- Post-trip rider reviews tied to completed trips, with duplicate-review protection

**Admin & Analytics**
- Dashboard stats and per-driver trip aggregates for operational visibility

**Engineering Quality**
- Centralized exception handling with typed domain exceptions (`GlobalExceptionHandler`)
- Paginated API responses (`PageResponse`)
- Unit test coverage for core services and utilities

## Architecture

```
┌─────────────────┐        HTTPS / JWT        ┌───────────────────────┐
│  Angular SPA     │ ───────────────────────▶ │  Spring Boot REST API │
│  (frontend/)      │ ◀─────────────────────── │  (backend/)            │
└─────────────────┘        JSON over HTTP      └───────────┬───────────┘
                                                             │
                                                             ▼
                                                   ┌───────────────────┐
                                                   │   PostgreSQL DB    │
                                                   └───────────────────┘
```

- **Frontend** — standalone Angular components, an `AuthInterceptor` attaches the JWT to every request, an `ErrorInterceptor` centralizes API error handling.
- **Backend** — layered architecture: `controller → service → repository → entity`, with DTOs (`request`/`response`) isolating the API contract from persistence models.
- **Security** — Spring Security filter chain with a custom `JwtAuthenticationFilter`, stateless sessions.

## Folder Structure

```
ride_dispatch/
├── backend/                          # Spring Boot API
│   ├── src/main/java/com/credx/dispatchhub/
│   │   ├── config/                   # Security, data seeding, fare config
│   │   ├── controller/                # REST endpoints
│   │   ├── dto/{request,response,projection}/
│   │   ├── entity/                   # JPA entities
│   │   ├── enums/                    # DriverStatus, TripStatus, UserRole
│   │   ├── exception/                 # Domain exceptions + global handler
│   │   ├── repository/                # Spring Data repositories
│   │   ├── security/                  # JWT filter, user details, principal
│   │   ├── service/                   # Business logic
│   │   └── util/                     # Date, geo, phone-number helpers
│   ├── src/main/resources/application.yml
│   ├── src/test/java/...              # Unit tests
│   ├── application-example.env
│   └── pom.xml
├── frontend/                         # Angular SPA
│   └── src/app/
│       ├── core/
│       │   ├── guards/                # auth, guest, role
│       │   ├── interceptors/          # auth, error
│       │   ├── models/
│       │   └── services/
│       └── features/
│           ├── auth/                  # login, register
│           ├── dashboard/
│           ├── drivers/               # driver-list, incoming-request
│           ├── trips/                 # request-ride, trip-detail/history/list
│           └── shared/                # layout, reusable components
├── docs/
│   └── RTM.md                        # Requirements Traceability Matrix
├── RTM.md
└── .gitignore
```

## Technology Stack

| Layer | Technology |
|---|---|
| Backend language / runtime | Java 21 |
| Backend framework | Spring Boot 3.3.4 (Web, Data JPA, Security, Validation, Actuator) |
| Database | PostgreSQL (H2 for tests) |
| Auth | JWT (`jjwt`), Spring Security |
| Build tool | Maven |
| Frontend framework | Angular 20 (standalone components) |
| Language | TypeScript 5.8 |
| Reactive layer | RxJS 7.8 |
| Styling | SCSS |

## Installation

### Prerequisites
- Java 21+
- Maven 3.9+
- Node.js 20+ and npm
- PostgreSQL 14+ (or use the H2 in-memory profile for a quick local run)

### Backend

```bash
cd backend
cp application-example.env .env   # then edit values as needed
mvn clean install
mvn spring-boot:run
```

The API starts on `http://localhost:8080`.

### Frontend

```bash
cd frontend
npm install
npm start
```

The app starts on `http://localhost:4200` and expects the API at `http://localhost:8080` by default.

## Configuration

Backend configuration is environment-driven (see `backend/application-example.env`). Key variables:

| Variable | Purpose | Default (dev only) |
|---|---|---|
| `DB_URL` | PostgreSQL JDBC URL | `jdbc:postgresql://localhost:5432/dispatchhub` |
| `DB_USERNAME` / `DB_PASSWORD` | DB credentials | `dispatchhub` / `dispatchhub` |
| `JWT_SECRET` | Base64 HMAC-SHA256 signing key | dev placeholder — **must** be regenerated for any non-local environment |
| `JWT_EXPIRATION_MS` | Token lifetime (ms) | `86400000` (24h) |
| `JWT_ISSUER` | JWT issuer claim | `dispatchhub-api` |
| `CORS_ALLOWED_ORIGINS` | Allowed frontend origin(s) | `http://localhost:4200` |

Frontend API base URL is set in `frontend/src/environments/environment.ts` (dev) and `environment.prod.ts` (production build).

## API Overview

REST endpoints are grouped by controller:

| Controller | Responsibility |
|---|---|
| `AuthController` | Register, login, token issuance |
| `RiderController` | Rider profile, trip requests |
| `DriverController` | Driver profile, availability, location, nearby lookup |
| `TripController` | Trip lifecycle: request → accept → complete/cancel, fare estimate, reviews |
| `AdminController` | Dashboard stats, driver trip aggregates |

All endpoints (except register/login) require a valid `Authorization: Bearer <token>` header. Full request/response contracts are defined by the DTOs under `dto/request` and `dto/response`.

## Security

- Stateless JWT authentication with a custom `JwtAuthenticationFilter` ahead of Spring Security's chain
- Role-based authorization (Rider / Driver / Admin) enforced both server-side and via Angular route guards
- Centralized, typed exception handling (`GlobalExceptionHandler`) avoids leaking stack traces to clients
- Secrets are environment-driven, never hardcoded in source; `application-example.env` ships only clearly-labeled dev placeholders
- **Before production deployment:** regenerate `JWT_SECRET` (`openssl rand -base64 64`) and remove the default fallback value in `application.yml` so the app fails fast if the env var isn't set

## Performance

- Fare estimation and geo lookups (`GeoUtils`) run in-process without external calls on the hot path
- Paginated list endpoints (`PageResponse`) avoid unbounded result sets
- `open-in-view: false` prevents lazy-loading N+1 issues from leaking into the web layer

## Testing

Backend unit tests cover core services and utilities:

```bash
cd backend
mvn test
```

Covered: `AuthServiceTest`, `DriverServiceTest`, `ReviewServiceTest`, `TripServiceTest`, `GeoUtilsTest`, `PhoneNumberNormalizerTest`.

## Deployment

- Backend packages as a standard executable Spring Boot JAR (`mvn clean package` → `target/*.jar`)
- Frontend builds to static assets (`npm run build` → `frontend/dist/`), deployable behind any static host or reverse proxy
- Configure `CORS_ALLOWED_ORIGINS` and `environment.prod.ts` to match your deployed frontend/backend domains
- A `docker-compose.yml` is not currently included — see [Future Improvements](#future-improvements)

## Future Improvements

- Containerize backend + frontend + PostgreSQL with Docker Compose for one-command local spin-up
- CI/CD pipeline (build, test, lint) on push/PR
- Real-time trip status updates via WebSockets instead of polling
- Payment integration
- Integration/e2e test suite alongside existing unit tests

## License

Recommended: [MIT License](./LICENSE) — permissive, widely recognized, and standard for portfolio/hackathon projects. See the `LICENSE` file.

## Contributors

- **Kaustubh Pawar** — [@KaustubhP234](https://github.com/KaustubhP234) · [LinkedIn](https://linkedin.com/in/kaustubh-pawar-92320925b)

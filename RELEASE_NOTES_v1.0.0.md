# v1.0.0 — CredX Hiring Hackathon Round 2 Submission

**Tag:** `v1.0.0`
**Release title:** CredX Hiring Hackathon Round 2 Submission

## Overview

First stable release of the Ride Dispatch System: a Spring Boot REST API (Java 21 / Spring Boot 3.3.4)
paired with an Angular 20 single-page frontend, covering the full rider → driver → admin trip workflow.

## Features

- JWT-based authentication with role-based access control (Rider / Driver / Admin)
- Rider profile management and trip requests
- Driver profile, live availability, and geolocation-based nearby-driver lookup
- Full trip lifecycle: request → fare estimate → accept → complete / cancel, with status history
- Configurable fare model (base fare, per-km rate, per-minute rate, surge multiplier)
- Post-trip review system with duplicate-review protection
- Admin dashboard with aggregate stats and per-driver trip analytics
- Angular frontend with route guards, auth/error HTTP interceptors, and dedicated views for
  auth, dashboard, driver management, and the full trip flow (request/detail/history/list)

## Bug Fixes

N/A for this initial release — no prior tagged version exists to diff bug fixes against.

## Performance

- In-process fare/geo calculations avoid external calls on hot paths
- Paginated list endpoints (`PageResponse`) prevent unbounded query results
- `open-in-view: false` avoids lazy-loading N+1 queries leaking into the web layer

## Security

- Stateless JWT sessions via a custom `JwtAuthenticationFilter`
- Centralized, typed exception handling — no stack traces leaked to API clients
- All secrets environment-driven; only clearly-labeled dev placeholders committed
  (`backend/application-example.env`)
- **Operator action required before production:** regenerate `JWT_SECRET`
  (`openssl rand -base64 64`) and remove its default fallback in `application.yml`

## Documentation

- Full project `README.md`: overview, architecture, setup, configuration, API summary,
  security notes, testing, deployment guidance, and future roadmap
- Requirements Traceability Matrix (`RTM.md`)
- MIT `LICENSE`

## Known Gaps / Not Included

- No Docker Compose / containerized setup yet
- No CI/CD pipeline configured yet
- No end-to-end/integration test suite (unit tests only)

These are tracked under "Future Improvements" in the README.

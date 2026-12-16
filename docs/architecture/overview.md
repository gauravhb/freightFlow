# Architecture overview

## Shape
One deployable application (a **modular monolith**) plus one PostgreSQL database.

```
Browser (React SPA) ──HTTPS──► Caddy (TLS) ──► Spring Boot app ──► PostgreSQL 16
                                                │  ├─ serves the built SPA (static files)
                                                │  ├─ REST API /api/v1/**
                                                │  ├─ public tracking API /api/v1/public/**
                                                │  └─ scheduled jobs (auto-extend, rail poll, snapshot)
                                                └─► adapters: GSP (EWB), rail status, SMS  [mocks now]
```

Why: one small server, one thing to deploy and back up, no message broker or cache needed at
1,000–3,000 containers a month (~100 new bookings/day, a few thousand rows/day).

## Backend modules (`backend/src/main/java/com/freightflow/<module>`)
| Module | Owns |
|---|---|
| `common` | tenant context, clock, errors, audit writer, number sequences, ID generation |
| `tenancy` | tenant, settings, secrets |
| `auth` | users, password/OTP sign-in, sessions |
| `booking` | booking, container, stages, POD |
| `lr` | LR numbers, versions, PDF |
| `ewb` | EWB fetch, Part B, GSP adapter |
| `extension` | auto-extend engine, extension log |
| `rail` | rakes, RR/FNR link, rail status adapter, tracker |
| `location` | location events, daily snapshot |
| `exception` | computed exceptions, acknowledgements |
| `charges` | freight, ground rent |
| `controltower` | summary read model |
| `tracking` | public tracking |

Rules between modules:
- A module calls another only through its public service class (`<Module>Service`), never its repository.
- Each module owns its tables; other modules read them through the owning service.
- External systems only through adapter interfaces inside the owning module, with a mock implementation chosen by configuration (`freightflow.adapters.gsp=mock|<vendor>`).

## Cross-cutting rules
- **Multi-tenancy.** Every business table has `tenant_id NOT NULL`. The signed-in user's tenant is held in `TenantContext`; every repository query filters by it. Tests prove isolation per feature. (Postgres Row-Level Security can be added later as a second guard.)
- **Time.** Stored as `timestamptz` (UTC). Business rules are evaluated in `Asia/Kolkata`. All code gets time from an injected `java.time.Clock`; tests and e2e use a movable clock.
- **Money.** Integer paise (`bigint`). Formatted as ₹ in the UI.
- **Numbering.** `number_sequence` table, row-locked (`SELECT … FOR UPDATE`) per tenant + series + period, so numbers are gap-free and unique.
- **Audit.** Append-only `audit_log` for every user action and every external call (request/response redacted of secrets). Not shown in the UI for now.
- **Idempotency.** External filings carry an idempotency key with a unique constraint (Part B: EWB + leg + payload hash; extension: EWB + expiry).
- **Errors.** API errors are RFC 7807 problem+json with a stable `code` (e.g. `NOT_TRANSPORTER`, `INVALID_RR`).
- **Secrets.** GSP credentials encrypted with AES-GCM using a key from the environment; never returned or logged.

## Scheduled jobs
| Job | When | Idempotency |
|---|---|---|
| Auto-extend | every 15 min + on start | unique (ewb_id, old_expiry) in `ewb_extension` |
| Rail poll | every 30 min | events unique (rake_id, station, event_type, event_at) |
| Location snapshot | 21:00 IST daily + catch-up on start | unique (booking_id, day) |
| Part B retry | every 5 min | idempotency key on `ewb_partb` |

Single instance, so Spring `@Scheduled` is enough; database unique constraints make each job safe
to re-run. If we ever run two instances, add ShedLock.

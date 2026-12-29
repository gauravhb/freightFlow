# FreightFlow – guide for coding agents

FreightFlow is a multi-tenant SaaS for road–rail–road container operators in India.
First tenant: **Relink Logistics and Multimodal Pvt Ltd** (GSTIN 27AAPCR0094M1ZR).
Core value: e-Way Bill (EWB) compliance on autopilot (Part B updates, auto-extension)
and rail visibility (RR/FNR linking and tracking).

This file is the entry point. Keep it short. Detail lives in the files it links to:
read them **when the task needs them**, not all at once.

## 1. Repository map

| Path | What it is |
|---|---|
| `docs/product/glossary.md` | One meaning per business term (Booking, LR, EWB, Part B, RR, FNR…). Read before writing any spec or UI text. |
| `docs/specs/` | **Feature specs: the source of truth for behaviour.** One file per feature. |
| `docs/specs/_template.md` | Template for a new feature spec. |
| `docs/architecture/` | Overview, data model, API, tech stack and hosting, testing, delivery plan. |
| `backend/` | Java 21 + Spring Boot 3 modular monolith, package `com.freightflow.<module>`; tests in `backend/src/test` (`*IT.java` = API integration tests). |
| `frontend/` | React + TypeScript + Vite; screens in `src/features/<feature>/`. |
| `e2e/` | Playwright user-journey tests, one file per feature (`./run-stack.sh` starts the stack). |
| `deploy/` | Docker Compose (Caddy → app → PostgreSQL) and backup script for one VM. |
| `prototype/` | Clickable HTML demo shown to the client. Reference for screens, wording and flows. Do not extend it as the product. |
| `docs/screens/` | Screenshots of the prototype. |

## 2. Feature index

When a request mentions any of these words, or touches any of these code paths,
the row's spec governs the work.

| Feature | Words that point to it | Spec | Backend module | Frontend feature |
|---|---|---|---|---|
| Sign-in and users | login, password, OTP, user, logout, tenant, role, admin, ops staff | `docs/specs/auth.md` | `auth`, `tenancy` | `features/auth` |
| Bookings | booking, BKG, new booking, container, invoice, consignor, consignee, POD, stage | `docs/specs/booking.md` | `booking` | `features/bookings` |
| Lorry receipt (LR) | LR, lorry receipt, revision, version, superseded, PDF, print, QR | `docs/specs/lr.md` | `lr` | `features/lr` |
| e-Way Bill and Part B | EWB, e-way bill, Part B, vehicle update, transporter, GSP, NIC | `docs/specs/ewb.md` | `ewb` | `features/ewb` |
| Auto-extend | extension, extend, validity, expiry, window, 200 km, scheduler | `docs/specs/auto-extend.md` | `extension` | `features/extend` |
| Rail tracker | RR, FNR, eT-RR, rake, train, rail, station, ETA, FOIS | `docs/specs/rail-tracker.md` | `rail` | `features/rail` |
| ULIP FOIS integration | ULIP, FOIS feed, automatic rail status, poll, SaaS provider | `docs/specs/ulip-fois.md` | `rail` | `features/rail`, `features/settings` |
| Location history | location, snapshot, 21:00, daily place, source, confidence | `docs/specs/location-history.md` | `location` | `features/location` |
| Exceptions | exception, needs attention, alert, over free time, dwell, failed extension | `docs/specs/exceptions.md` | `exception` | `features/exceptions` |
| Control tower | dashboard, control tower, home, counts, overview | `docs/specs/control-tower.md` | `controltower` | `features/tower` |
| Charges (retired) | charges, freight, ground rent, detention, billing | `docs/specs/charges.md` (retired; freight in `booking.md`, `lr.md`) | – | – |
| Public tracking | tracking link, booking link, LR link, QR page, customer view, share | `docs/specs/public-tracking.md` | `tracking` | `features/track` |
| Settings | settings, LR format, terms, free time, alert recipients | `docs/specs/settings.md` | `tenancy` | `features/settings` |

Cross-cutting rules (multi-tenancy, IST time, audit, money, numbering) are in
`docs/architecture/overview.md` and apply to every feature.

## 3. Workflow for every change (follow it without being asked)

1. **Load.** Match the request to the feature index. Read the matching spec(s), the
   specs listed under "Related" in them, and the glossary. Tell the user in one line
   which specs you loaded. If nothing matches, say so and treat it as a new feature.
2. **Discuss.** Ask clarifying questions. Agree what should change. Present a short
   plan of action and wait for confirmation (the user's standing preference).
3. **Propose the spec update first.** Before touching code, show the exact spec changes
   as rule IDs: added / changed (old → new) / removed, plus any new test scenarios.
   Ask the user to approve. Do not write code until they do.
4. **Update the spec**, including its Decision log (dated one-liner) and Test scenarios.
5. **Implement** the code for the agreed rules.
6. **Test thoroughly** (section 4). A feature is not done until all three test layers
   for it exist and pass.
7. **Keep spec and code in step.** Spec, code and tests go in the same branch and
   commit series. If the code shows the spec is wrong or incomplete, stop and propose a
   spec fix; never change behaviour silently.
8. **Report.** Summarise: specs changed (rule IDs), code changed, tests added, test
   results with counts. Say plainly if anything was skipped or is failing.

- **New feature:** create `docs/specs/<feature>.md` from the template, add a row to the
  feature index above, then steps 2–8.
- **Small bug fix where the spec is already right:** skip step 3, add a regression test
  named after the broken rule ID, and say "spec unchanged" in the report.
- **Decision that affects several features** (for example a data-model change): record it
  in `docs/architecture/` and in each affected spec's Decision log.

## 4. Testing rules (summary – full detail in `docs/architecture/testing.md`)

Goal: prove the feature works as it would in production, through the same doors a user
or another system uses.

- **Rule-level tests (unit).** Every rule ID in the spec has at least one test whose
  name starts with the rule ID, e.g. `EXT-003 new validity is 1 day per 200 km, min 1`.
- **API integration tests.** Start the real backend against a **real PostgreSQL of the
  production version** (Testcontainers by default; a Docker Compose test stack is fine).
  Call the HTTP API, let it write to the database, then assert on the API response and
  on the stored rows. Never use an in-memory database substitute (H2 etc.). Outside
  systems (GSP, rail feed, SMS) are replaced by the project's mock adapters or a stub
  HTTP server – never call real government or paid services from tests.
- **UI journey tests (Playwright).** Run the real frontend + backend + database. Each
  test follows a **user journey** from the spec's Test scenarios – the way an operations
  user actually works through their day (sign in → find the container → act → see the
  result reflected elsewhere, e.g. on the control tower or exception list) – not
  isolated create/read/update/delete checks. Assert on what the user sees.
- **Time-based behaviour** (auto-extend, snapshot, free time) is tested by moving a
  controllable test clock, never by sleeping.
- **Tenant isolation**: every feature has at least one API test proving tenant B cannot
  read or change tenant A's data.
- Run the full suite for the touched modules before reporting done. Report the numbers.

## 5. Conventions

- Language: Java 21 / Spring Boot 3 backend, React + TypeScript frontend, PostgreSQL 16.
- All times are stored in UTC and shown in **IST**. Business rules (midnight expiry,
  21:00 snapshot) are evaluated in IST.
- Every table with business data has `tenant_id`; access goes through the tenant context.
- Database changes only through Flyway migrations; never edit an applied migration.
- External systems only through adapter interfaces in the owning module, each with a mock.
- UI text follows the glossary and the prototype wording. Lead with Invoice → EWB → LR → RR;
  the Booking No. stays subtle.
- Do not add a feature, field or screen that no spec asks for. Propose it instead.

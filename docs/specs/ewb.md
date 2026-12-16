# e-Way Bill and Part B

**Status:** agreed (prototype)
**Rule prefix:** `EWB`
**Related:** `booking.md`, `auto-extend.md`, `rail-tracker.md` (rail Part B), `exceptions.md` (Part B not updated)

## Purpose
FreightFlow fetches each booking's EWB, checks the tenant is the transporter, and files
every Part B update through a GSP so the EWB always shows the real conveyance.

## Rules
- **EWB-001** EWB number is 12 digits. Fetch goes through the GSP adapter (mock until a GSP is chosen).
- **EWB-002** If the EWB's transporter GSTIN is not the tenant's GSTIN, the booking is blocked (`BKG-002`).
- **EWB-003** Part B follows the journey: road (first-mile truck) → rail (RR number, Multi-Transport Mode) → road (last-mile truck). Out-of-order filing is rejected.
- **EWB-004** First-mile Part B is filed when the booking is saved. Rail Part B is filed when the RR is linked. Last-mile Part B is filed when the last-mile truck is recorded.
- **EWB-005** File only when the conveyance actually changes; a repeat of the same vehicle/RR is not filed again (idempotency key: EWB no + leg + payload hash).
- **EWB-006** Transient GSP failures (timeouts, 5xx) are retried with backoff (1 min, 5 min, 15 min); business rejections are not retried and their message is shown.
- **EWB-007** If Part B lags the container's current leg, the exception "Part B not updated" is raised (`EXC-001`). The user can file it from the exception or from the EWB tab.
- **EWB-008** Every GSP call is stored in the audit log with request, response, error code, actor and time.
- **EWB-009** The EWB tab shows: EWB number, generated, valid until, distance, transporter, Part B history (mode, vehicle/RR, from place, filed at, by) and the extension log.
- **EWB-010** GSP credentials are stored per tenant, encrypted; never returned by any API or written to logs.

## Screens and user actions
- Booking detail → e-Way Bill tab. "File Part B" action when lagging.

## Data and APIs touched
- Tables: `ewb`, `ewb_partb`, `gsp_call` (audit of external calls).
- API: `POST /ewb/fetch` (used by new booking), `GET /bookings/{id}/ewb`, `POST /bookings/{id}/ewb/partb` (file pending update).
- Adapter: `GspClient` with `fetch`, `updatePartB`, `extend`; `MockGspClient` with controllable outcomes.

## Edge cases
- GSP down at booking save: booking saved, Part B queued for retry, exception if still failing after retries.
- Demo/mock EWB numbers: `612225031188` = tenant assigned; `612225034410` = other transporter.

## Out of scope (for now)
- Cancel / regenerate EWB, Part A changes, consignor tasks, daily LR↔EWB reconciliation report, RR validation read-back alert, 360-day ceiling flag.

## Test scenarios
### API integration
- **EWB-IT-01** Fetch assigned EWB → 200 with parties/invoice/validity; other transporter → 422 `NOT_TRANSPORTER`.
- **EWB-IT-02** Booking save → one `ewb_partb` road row + one `gsp_call` row; repeat same truck → no second GSP call.
- **EWB-IT-03** Mock returns 503 twice then OK → three calls recorded, Part B filed once.
- **EWB-IT-04** Mock returns business rejection → no retry, exception raised, message stored.
- **EWB-IT-05** Filing last-mile before rail → 409.
- **EWB-IT-06** No API response or log line contains the GSP password (grep captured logs).

### UI journeys
- **EWB-UI-01** *Checking a container's paperwork*: Neha opens a container on rail → EWB tab shows Part B history road → rail with the RR number and valid-until.
- **EWB-UI-02** *Clearing a Part B gap*: GSP mock fails the rail filing → Control tower shows "Part B not updated" → Neha opens it → clicks File Part B → success → exception disappears and EWB tab shows the rail entry.

## Decision log
- 2026-12-16: FreightFlow files all updates through a GSP; tenant staff never use the NIC portal.
- 2026-12-16: No chase workflow when not transporter: block.

# Rail tracker and RR/FNR linking

**Status:** agreed (prototype)
**Rule prefix:** `RAIL`
**Related:** `booking.md` (stage), `ewb.md` (rail Part B), `location-history.md` (station events)

## Purpose
Railway visibility is the core differentiator. Each container is linked to its RR and
FNR, and the Rail tracker shows every container on rail with its latest status.

## Rules
- **RAIL-001** RR and FNR are entered manually (from FOIS) in the booking's **Rail** tab, one booking at a time.
- **RAIL-002** RR is 9 digits; FNR is 11 digits. Invalid input is rejected with a clear message.
- **RAIL-003** One RR/FNR belongs to one rake and may be shared by many of the tenant's containers. Entering an RR that already exists links the booking to that existing rake.
- **RAIL-004** Linking requires stage = At origin terminal (or First mile, which first records gate-in). On link: stage → On rail, rail Part B is filed (`EWB-004`).
- **RAIL-005** Rake status (running status, last station, station events, ETA) comes from a rail-status adapter. It is a mock now (FOIS/ULIP later).
- **RAIL-006** Rail events arrive late and out of order; they are stored as received and a newer event is never overwritten by an older one.
- **RAIL-007** When the rake reaches the destination terminal, every linked booking moves to At destination terminal.
- **RAIL-008** The Rail tracker lists every container on rail or arrived with a rake: Container, EWB / invoice, RR / FNR, From → To, Last station, ETA, Status (Running / Arrived). Sorted by ETA.
- **RAIL-009** Filters: All / Running / Arrived, plus search by container, EWB, invoice, RR or FNR. Arrived rows show "—" for ETA.
- **RAIL-010** Clicking a row opens the booking's Rail tab.
- **RAIL-011** The Rail tab shows RR, FNR, from → to, rake events (station, time) and ETA; RR/FNR can be corrected until the rake has arrived.

## Screens and user actions
- `#rail` Rail tracker (`docs/screens/4-rail-tracker.png`); booking detail → Rail tab.

## Data and APIs touched
- Tables: `rake` (rr_no, fnr, from, to, eta, status), `rake_event`, `booking.rake_id`.
- API: `PUT /bookings/{id}/rail` (link RR+FNR), `GET /bookings/{id}/rail`, `GET /rail/tracker?status=&q=`.
- Adapter: `RailStatusClient` (`MockRailStatusClient` generates station events from a route table and the clock).
- Job: rail poll every 30 minutes for running rakes.

## Edge cases
- Same RR entered with a different FNR → rejected (409).
- Event for a station already passed arrives after a later station → stored, last station unchanged.

## Out of scope (for now)
- eT-RR PDF upload and parsing; bulk linking of many containers at once; live FOIS/ULIP feed; RR validation read-back.

## Test scenarios
### API integration
- **RAIL-IT-01** Link valid RR/FNR at terminal → stage rail, rake row created, rail Part B filed (GSP mock called once).
- **RAIL-IT-02** Second booking with same RR → same rake id, no duplicate rake.
- **RAIL-IT-03** 8-digit RR or 10-digit FNR → 422.
- **RAIL-IT-04** Mock feed delivers events out of order → last station is the latest by event time.
- **RAIL-IT-05** Rake arrival event → all linked bookings arrived.
- **RAIL-IT-06** Tracker filter `running`/`arrived` and search by FNR return the right rows.

### UI journeys
- **RAIL-UI-01** *Container goes on the train*: Neha opens a container at the origin terminal → Rail tab → enters RR and FNR from FOIS → sees "On rail" → opens Rail tracker → finds it by FNR → row shows last station and ETA.
- **RAIL-UI-02** *Morning rail check*: Neha opens Rail tracker → filters Running → (clock moves, rake arrives) → switches to Arrived → the container is there with "—" ETA → clicks it → booking Rail tab shows the arrival event.

## Decision log
- 2026-12-16: Renamed "Rail linking" to "Rail tracker". Bulk RR linking removed; RR/FNR only in the booking's Rail tab.
- 2026-12-16: eT-RR upload parked (no public ULIP/FOIS API for eT-RR; upload is the realistic route later).

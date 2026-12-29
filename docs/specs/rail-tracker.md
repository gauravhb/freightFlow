# Rail tracker and RR/FNR linking

**Status:** agreed (handover 29 Dec 2026)
**Rule prefix:** `RAIL`
**Related:** `ulip-fois.md` (automatic rail status), `booking.md` (stage), `ewb.md` (rail Part B), `location-history.md` (station events)

## Purpose
Railway visibility is the core differentiator. Each container is linked to its RR and
FNR, and the Rail tracker shows every container on rail with its latest status.

## Rules
- **RAIL-001** RR and FNR are linked either manually (from FOIS) in the booking's **Rail** tab, one booking at a time, or by uploading the eT-RR PDF (`RAIL-012`).
- **RAIL-002** RR is 9 digits; FNR is 11 digits. Invalid input is rejected with a clear message.
- **RAIL-003** One RR/FNR belongs to one rake and may be shared by many of the tenant's containers. Entering an RR that already exists links the booking to that existing rake.
- **RAIL-004** Linking requires stage = At origin terminal (or First mile, which first records gate-in). On link: stage → On rail, rail Part B is filed (`EWB-004`).
- **RAIL-005** Rake status (running status, last station, station events, ETA) is recorded **manually by Ops** (`RAIL-013`) and, once ULIP access is approved, also by the ULIP FOIS adapter (`ulip-fois.md`). The mock feed runs only in development and test (`ff.rail.feed=mock`); production runs with no feed (`none`) until the live adapter exists. Every event stores its source (Feed / Manual).
- **RAIL-006** Rail events arrive late and out of order; they are stored as received and a newer event is never overwritten by an older one.
- **RAIL-007** When the rake reaches the destination terminal, every linked booking moves to At destination terminal.
- **RAIL-008** The Rail tracker lists every container on rail or arrived with a rake: Container, EWB / invoice, RR / FNR, From → To, Last station, ETA, Status (Running / Arrived). Sorted by ETA.
- **RAIL-009** Filters: All / Running / Arrived, plus search by container, EWB, invoice, RR or FNR. Arrived rows show "—" for ETA.
- **RAIL-010** Clicking a row opens the booking's Rail tab.
- **RAIL-011** The Rail tab shows RR, FNR, from → to, rake events (station, event, time, source) and ETA; RR/FNR can be corrected until the rake has arrived.
- **RAIL-012** **eT-RR upload.** On the Rail tracker, Ops uploads an eT-RR PDF (max 5 MB). FreightFlow reads RR number, FNR (if printed), from and to station codes, RR date and the container numbers. It then shows a confirmation before linking anything: **matched** = the tenant's own open bookings with that container number at First mile or At origin terminal (will be linked); **already linked** = on this RR already; **unmatched** = container numbers in the PDF with no such booking (listed, not linked). If FNR is not printed, Ops types it on the confirmation. Confirm links every matched booking exactly as a manual link does (`RAIL-004`, rail Part B per `EWB-011`). An unreadable PDF (no RR found) is rejected with a clear message. The PDF, the parsed values, the user and the time are stored.
- **RAIL-013** **Manual rail status.** In the Rail tab, Ops records a station event for the rake: station, event (Departed / Passed / Arrived), time (IST, not in the future) and optionally a new ETA. It is stored with source Manual and applies to every booking on that rake. The ordering rules of `RAIL-006` apply. "Arrived" at the rake's destination station moves the linked bookings to At destination terminal (`RAIL-007`).

## Screens and user actions
- `#rail` Rail tracker (`docs/screens/4-rail-tracker.png`); booking detail → Rail tab.

## Data and APIs touched
- Tables: `rake` (rr_no, fnr, from, to, from_code, eta, status), `rake_event` (+ source, created_by), `booking.rake_id`, `rr_upload` (pdf, parsed values, uploaded_by, confirmed_at).
- API: `PUT /bookings/{id}/rail` (link RR+FNR), `GET /bookings/{id}/rail`, `POST /bookings/{id}/rail/events` (manual event), `GET /rail/tracker?status=&q=`, `POST /rail/ett-rr` (upload, base64 JSON body → preview), `POST /rail/ett-rr/{id}/confirm`.
- Adapter: `RailStatusClient` (`MockRailStatusClient` in dev/test generates station events from a route table and the clock; `NoRailStatusClient` in production until ULIP/FOIS).
- Job: rail poll every 30 minutes for running rakes.

## Edge cases
- Same RR entered with a different FNR → rejected (409).
- Event for a station already passed arrives after a later station → stored, last station unchanged.
- eT-RR names a container that is open with another tenant → unmatched (never revealed as another tenant's).
- eT-RR for an RR already linked with a different FNR → rejected (409), as for manual entry.

## Out of scope (for now)
- Live FOIS/ULIP feed (adapter seam only); scanned (image-only) eT-RR PDFs; leased-wagon and parcel RRs in the upload.

## Test scenarios
### API integration
- **RAIL-IT-01** Link valid RR/FNR at terminal → stage rail, rake row created, rail Part B filed (GSP mock called once).
- **RAIL-IT-02** Second booking with same RR → same rake id, no duplicate rake.
- **RAIL-IT-03** 8-digit RR or 10-digit FNR → 422.
- **RAIL-IT-04** Mock feed delivers events out of order → last station is the latest by event time.
- **RAIL-IT-05** Rake arrival event → all linked bookings arrived.
- **RAIL-IT-06** Tracker filter `running`/`arrived` and search by FNR return the right rows.

- **RAIL-IT-07** Upload eT-RR fixture listing 3 containers: 2 tenant bookings at terminal + 1 unknown → preview 2 matched, 1 unmatched, nothing linked; confirm → both on rail, one rake, two rail Part B filings; PDF and user stored.
- **RAIL-IT-08** Upload a PDF with no RR → 422; tenant B's container in the PDF → unmatched for tenant A.
- **RAIL-IT-09** Manual "Passed" event → last station updated, source Manual; older manual event after it → stored, last station unchanged; manual "Arrived" at destination → bookings arrived.
- **RAIL-IT-10** Production profile has no mock feed (`NoRailStatusClient` bean).

### UI journeys
- **RAIL-UI-01** *Container goes on the train*: Neha opens a container at the origin terminal → Rail tab → enters RR and FNR from FOIS → sees "On rail" → opens Rail tracker → finds it by FNR → row shows last station and ETA.
- **RAIL-UI-02** *Morning rail check*: Neha opens Rail tracker → filters Running → (clock moves, rake arrives) → switches to Arrived → the container is there with "—" ETA → clicks it → booking Rail tab shows the arrival event.
- **RAIL-UI-03** *Loading a rake from the eT-RR*: Neha opens Rail tracker → Upload eT-RR → sees 2 matched, 1 unmatched → confirms → both containers appear as Running with the RR → one booking's EWB tab shows the rail Part B.
- **RAIL-UI-04** *Station update by phone*: Neha opens a container on rail → Rail tab → records "Passed Kota" with a new ETA → Rail tracker shows Kota and the ETA → records "Arrived" at the destination → booking shows At destination terminal.

## Decision log
- 2026-12-16: Renamed "Rail linking" to "Rail tracker". Bulk RR linking removed; RR/FNR only in the booking's Rail tab.
- 2026-12-16: eT-RR upload parked (no public ULIP/FOIS API for eT-RR; upload is the realistic route later).
- 2026-12-29: Handover 29 Dec: eT-RR PDF upload with container matching is in (RAIL-012, replaces the 16 Dec parking). Rail status is manual now plus ULIP/FOIS later (RAIL-005, RAIL-013, decision 23); the mock feed is dev/test only. Parser built against our own fixture until the sample eT-RR (RR 282000012) is supplied.
- 2026-12-29: Automatic rail status specified in `ulip-fois.md` (ULIP used for FOIS only).

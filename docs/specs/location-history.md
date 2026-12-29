# Location history

**Status:** agreed (prototype)
**Rule prefix:** `LOC`
**Related:** `rail-tracker.md` (rail events), `auto-extend.md` (from place), `booking.md`

## Purpose
One trusted place per container per day, so extensions, delay and damage claims rest on
a sound record instead of phone calls.

## Rules
- **LOC-001** Location events come from: terminal (gate-in/out), rail (feed or manual station event), ops manual entry. Each has place, **state**, **PIN code**, time, source and confidence. Terminal and station state/PIN come from the place catalog; Ops enter them for a manual location (both required, PIN = 6 digits).
- **LOC-002** Source precedence (high → low): Terminal > Rail feed > Ops manual. A lower source never overwrites a higher one for the same day.
- **LOC-003** At **21:00 IST** every day a snapshot commits one location per open container for that IST day: the best event of the day by precedence, then latest time.
- **LOC-004** A container with no event that day gets "No movement" with the previous place carried forward and a reason; never blank.
- **LOC-005** The snapshot job is idempotent: running it twice for the same day changes nothing. A missed day is caught up on next start.
- **LOC-006** Committed days are never silently rewritten; a late higher-precedence event for a committed day is stored and shown as a correction note.
- **LOC-007** The Location history tab shows one row per day (date, place, source, note), newest first, plus today's latest event marked "Not yet committed".
- **LOC-008** Ops can add a manual location event (place, state, PIN, time, note).
- **LOC-009** Next to each day's place the tab shows **"EWB showed"**: the from-place of the latest Part B or extension filed up to the end of that IST day, so the internal and EWB records can be compared. A difference is not an exception by itself.

## Screens and user actions
- Booking detail → Location history tab (`docs/screens/9-location-history-*.png`).

## Data and APIs touched
- Tables: `location_event`, `location_snapshot` (unique booking + day).
- API: `GET /bookings/{id}/locations`, `POST /bookings/{id}/locations`, `POST /snapshots/run` (admin/test).
- Job: snapshot at 21:00 IST.

## Out of scope (for now)
- GPS, driver app, terminal EDI feed, customer/partner claims (lowest source, later), coordinates on a map.

## Test scenarios
### API integration
- **LOC-IT-01** Events from rail and manual on the same day → snapshot picks rail.
- **LOC-IT-02** No events → "No movement" row with previous place.
- **LOC-IT-03** Run snapshot twice → one row per booking/day.
- **LOC-IT-04** Clock moved 3 days with app stopped → start → 3 days caught up.
- **LOC-IT-05** LOC-009 rows carry the EWB place of the day (Part B road place on day 1, extension place on day 3).
- **LOC-IT-06** Manual location without PIN or with a 5-digit PIN → 422.

### UI journeys
- **LOC-UI-01** *Building a delay claim*: Neha opens a delivered container → Location history → sees one row for each day of the journey with source labels, including a "No movement" day at the terminal.
- **LOC-UI-02** *Manual update*: Neha adds a manual location for a truck on the road → it appears as today's latest (not yet committed) → after 21:00 (clock moved) it is committed.

## Decision log
- 2026-12-16: Tab renamed "Location" → "Location history"; one committed location per day at 21:00 IST.
- 2026-12-29: Handover 29 Dec: events carry state and PIN (needed for extensions); "EWB showed" column back from the prototype (LOC-009). Customer/partner claim source deferred.

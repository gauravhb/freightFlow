# Auto-extend

**Status:** agreed (prototype)
**Rule prefix:** `EXT`
**Related:** `ewb.md`, `location-history.md` (from-place), `exceptions.md` (Auto-extension failed)

## Purpose
EWBs expire mid-journey because rail and terminal time is not counted. FreightFlow
extends every open EWB automatically inside the legal window, so no one has to remember.

## Rules
- **EXT-001** Validity ends at 23:59 IST of the last valid day.
- **EXT-002** The extension window is from 8 hours before to 8 hours after expiry (expiry 23:59 → window 15:59 to 07:59 next day).
- **EXT-003** New validity = 1 day per 200 km of remaining distance (or part), minimum 1 day, ending 23:59 IST. Remaining distance never exceeds the distance declared on the EWB.
- **EXT-004** The extension is filed with the container's **current place** (latest location, not the dispatch place), remaining distance, and reason: "In transit" on a truck leg, "Transshipment" at a terminal or on rail.
- **EXT-005** The engine runs every 15 minutes (and on demand: "Run now"). It extends every open booking whose window is open, auto-extend is on, and the current expiry cycle has not been filed.
- **EXT-006** Never file outside the window. Never file twice for the same expiry (idempotency key: EWB no + current expiry).
- **EXT-007** Auto-extend is on by default per booking (tenant setting) and can be switched off per booking.
- **EXT-008** If filing fails after retries (EWB-006), the "EWB expiring" exception turns red with the GSP message (`EXC-002`); the user can Retry.
- **EXT-009** Every extension is logged: filed at, from place, state, PIN, remaining km, reason, remarks, transport document, old and new validity, filed by (engine or user), GSP reference.
- **EXT-010** The engine survives restarts: a missed run catches up on the next start if the window is still open.
- **EXT-011** Delivered bookings are never extended.
- **EXT-012** The extension request carries: current place, its **state** and **PIN code** (`LOC-001`), remaining distance (`EXT-003`), reason code and remarks, and the conveyance: on a truck leg the vehicle number; on rail mode Rail with the rail document number (`EWB-011`) as the transport document number. Reason mapping (in one place, *to verify in the GSP sandbox*): truck leg → consignment in movement, reason 99 Others, remarks "In transit by road"; at a terminal → consignment in transit (warehouse), reason 4 Transshipment; on rail → in movement by rail, reason 4 Transshipment. If the current place has no state/PIN, the latest earlier place that has them is used and the log says so.

## Screens and user actions
- `#extend` Auto-extend screen: list of open EWBs ordered by expiry with a window timeline, status, Retry; Run now; extension log.
- Control tower card "e-Way Bills expiring soon".
- Demo-only clock buttons (+1 h, +8 h) exist in the prototype; in the product the clock is real, tests move a test clock.

## Data and APIs touched
- Tables: `ewb` (expires_at, auto_extend), `ewb_extension`, scheduler tables (db-scheduler).
- API: `GET /extensions/upcoming`, `GET /extensions/log`, `POST /extensions/run`, `POST /bookings/{id}/ewb/extend` (manual/retry), `PATCH /bookings/{id}/ewb` (`autoExtend`).

## Edge cases
- Window spans midnight; expiry on 31 Dec; engine down for 3 hours inside the window.
- Remaining distance 0 (at destination) → still minimum 1 day.

## Out of scope (for now)
- Ship legs (20 km/day) – keep a seam in the validity calculator.
- 360-day cumulative ceiling flag.

## Test scenarios
### API integration
- **EXT-IT-01** Clock 8 h 1 min before expiry → run → nothing filed; clock 7 h 59 min before → run → filed once; run again → still once.
- **EXT-IT-02** Remaining 450 km → new expiry = 23:59 IST on day +3.
- **EXT-IT-03** From place equals latest location; reason "Transshipment" when stage is rail.
- **EXT-IT-04** Auto off → engine skips it.
- **EXT-IT-05** GSP mock fails permanently → exception `EXTFAIL` raised; manual retry with mock OK → extension filed and exception cleared.
- **EXT-IT-06** Restart app inside window (new context, same DB) → filed exactly once.
- **EXT-IT-07** EXT-003 cap: EWB declared 300 km, computed remaining 650 km → filed with 300 km, 2 days.
- **EXT-IT-08** EXT-012 on rail: GSP mock receives place, state, PIN, reason 4, mode Rail and doc no `F<code><RR>`; on a truck leg: reason 99 and the vehicle number.

### UI journeys
- **EXT-UI-01** *Night cover*: Neha sees on Control tower that an EWB expires tonight → opens Auto-extend → (test clock moves into the window, engine runs) → the row shows Extended with new validity → the log shows the from place → the booking's EWB tab shows the extension.
- **EXT-UI-02** *Failed extension*: GSP mock rejects → Control tower Needs attention shows the expiring EWB in red → Neha clicks Retry → success → item disappears.

## Decision log
- 2026-12-16: "EWB lapsed" is not an exception type: the system's job is to auto-extend before it lapses.
- 2026-12-29: Handover 29 Dec: extension request carries state, PIN, reason code, remarks and the RR as document on rail (EXT-012); remaining distance capped at the EWB distance (EXT-003). "EWB lapsed" is now an exception after all (`EXC-004`, GHB kept it); a failed extension shows as the red state of "EWB expiring".

# ULIP FOIS integration (automatic rail status)

**Status:** draft (waiting for ULIP access and API documentation)
**Rule prefix:** `ULIP`
**Related:** `rail-tracker.md` (station events, arrival, RAIL-005), `exceptions.md` (EXC-005 stale), `settings.md` (SET-010), `location-history.md` (rail events become locations)

## Purpose
Rail status (where the rake is, ETA, arrival) arrives automatically from Indian Railways' FOIS through
ULIP, so operations stop typing station events by hand. ULIP is used **only for FOIS**.

## Rules
- **ULIP-001** FreightFlow registers with ULIP **once, as a SaaS provider**. The ULIP credentials are deployment settings (`FF_ULIP_*`, secrets), never stored per tenant and never shown in the UI or logs. Without them the feed stays off (`FF_RAIL_FEED=none`); with `FF_RAIL_FEED=ulip` the ULIP FOIS adapter is the rail-status adapter (`RailStatusClient`).
- **ULIP-002** Each tenant switches ULIP rail tracking on or off in Settings (Admin, `SET-010`). Default off. When off, that tenant's rakes are never sent to ULIP.
- **ULIP-003** For a tenant with the switch on, every **running** rake (RR linked, not arrived) is looked up by **FNR** at the tenant's polling interval (`SET-010`; default 30 minutes, allowed 15–240). Arrived rakes are not polled.
- **ULIP-004** Each answer is turned into station events (station, Departed / Passed / Arrived, event time) and the latest ETA, with source **ULIP/FOIS**. A report already stored (same rake, station, type and time) is ignored. FOIS station codes not in our station list are shown as the code.
- **ULIP-005** "Arrived" at the RR's destination station moves every container on the rake to the destination terminal, exactly as a manual arrival does (`RAIL-013`). Rail events also become location events (`location-history.md`), so they reset the stale clock (`EXC-005`).
- **ULIP-006** Manual station events stay available. The latest event by event time sets last station and status, whatever its source.
- **ULIP-007** Every ULIP call is logged per tenant: FNR, result (ok / not found / error), response time, time of call. Credentials and tokens are never logged.
- **ULIP-008** A failed or timed-out call is retried at the next poll. No new exception type: a rake that stays silent for 48 h raises Location stale (`EXC-005`).
- **ULIP-009** Field mapping (request and response) follows the ULIP FOIS API documentation once received; until then the adapter is built and tested against a stub only.

## Screens and user actions
- Settings → Rail tracking via ULIP: on/off and polling interval (Admin only).
- Rail tab and Rail tracker: events show the source badge **ULIP/FOIS** (manual events keep "Manual · <user>").

## Data and APIs touched
- `tenant_settings`: `ulip_enabled`, `ulip_poll_minutes`.
- `rake`: `last_polled_at`.
- New `ulip_call` log table (tenant_id, rake_id, fnr, result, ms, called_at).
- `rake_event.source`: adds `ULIP`.
- Adapter: `UlipFoisClient` (live), `MockUlipFoisClient` (dev/test); tests use a stub HTTP server.

## Edge cases
- FNR unknown to FOIS → logged "not found"; no event; stale rule applies.
- ULIP returns an older position than a manual event → stored, last station unchanged.
- The same FNR on rakes of two tenants → each tenant polled and stored separately.
- Tenant switches ULIP off → polling stops at once; stored events stay.

## Out of scope (for now)
- FASTag, VAHAN, Sarathi and all other ULIP APIs.
- Fetching the eT-RR or RR details through ULIP.
- Alerts when ULIP is down (beyond EXC-005).

## Test scenarios
### API integration (real backend + real PostgreSQL, ULIP replaced by a stub HTTP server)
- **ULIP-IT-01** Tenant switch on, stub returns two station reports and an ETA for the FNR → rake last station and ETA updated, events stored with source ULIP, one `ulip_call` row per poll.
- **ULIP-IT-02** Stub returns "Arrived" at the destination station → all bookings on the rake arrived; next poll does not call the stub for that rake.
- **ULIP-IT-03** The same answer twice → no duplicate events.
- **ULIP-IT-04** Stub returns 500 / times out → call logged as error, nothing changed, retried at the next poll (clock moved by the interval).
- **ULIP-IT-05** Tenant A on, tenant B off → only tenant A's FNRs reach the stub; tenant B cannot read tenant A's calls or events.
- **ULIP-IT-06** Interval 60 → no call when the clock moves 30 min; a call when it moves 60 min.
- **ULIP-IT-07** No credentials logged: no stub request header value appears in `ulip_call` or the application log.

### UI journeys (Playwright, full stack, mock ULIP)
- **ULIP-UI-01** *Rail without typing*: Neha (Admin) switches on ULIP rail tracking in Settings → links RR/FNR on a container → clock moves → Rail tracker shows the station and ETA with the ULIP/FOIS badge → clock moves to arrival → booking shows At destination terminal, with no station typed by hand.

## Decision log
- 2026-12-29: ULIP used for FOIS only (no FASTag/VAHAN). FreightFlow applies as a SaaS provider: one platform credential, per-tenant on/off switch, per-tenant polling interval default 30 min (GHB). Draft until ULIP access and API documentation arrive.

# Public tracking

**Status:** agreed (prototype)
**Rule prefix:** `TRK`
**Related:** `lr.md` (QR), `rail-tracker.md`, `location-history.md`

## Purpose
Let consignors and consignees see where their container is, from the QR on the LR or a
shared link, without a login.

## Rules
- **TRK-001** Every booking has an unguessable tracking token (≥ 128 bits random). Link: `/t/<token>`.
- **TRK-002** No login. The page shows: tenant name/wordmark, LR number, headline status, journey steps (First mile, Terminal, Rail, Last mile), container number, from → to (city), expected or actual delivery date, EWB valid until, last 6 updates with time and place, "Powered by FreightFlow".
- **TRK-003** The page never shows prices, GSTINs, invoice value, consignee contact, driver names or mobile numbers.
- **TRK-004** On rail it shows the last seen station and time (without the FNR). Rail-feed updates use the station event name ("Departed", "Passed", "Arrived"); the feed's "RR issued, loading complete" is shown as "Loaded on train", and the ops RR link as "Booked on train".
- **TRK-005** Works on a mobile screen (360 px wide) without horizontal scrolling.
- **TRK-006** "Copy tracking link" in the LR tab copies the link.
- **TRK-007** Unknown token → "Tracking link not found" (404), no hint whether a booking exists.
- **TRK-008** Public endpoint is rate-limited per IP.

## Data and APIs touched
- `booking.tracking_token`; API: `GET /public/track/{token}` (no auth, separate DTO with only allowed fields).

## Out of scope (for now)
- Customer login, notifications (daily digest, push), branded domain.

## Test scenarios
### API integration
- **TRK-IT-01** Valid token → 200 with allowed fields only; JSON contains no GSTIN pattern, no `₹`/amount fields, no mobile numbers.
- **TRK-IT-02** Unknown token → 404; 100 rapid calls → 429.

### UI journeys
- **TRK-UI-01** *Customer checks their container*: Neha copies the tracking link from the LR tab → a fresh browser context (no session, phone viewport) opens it → sees "On the train", last station and expected delivery → no prices or GSTIN visible.

## Decision log
- 2026-12-16: Public page, no login, for the first release.
- 2026-12-16: Rail-feed updates get their own public wording (TRK-004) so the same step is not shown twice as "Booked on train". *(changed without prior approval — pending review)*

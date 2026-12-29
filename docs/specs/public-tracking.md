# Public tracking

**Status:** agreed (handover 29 Dec 2026)
**Rule prefix:** `TRK`
**Related:** `lr.md` (QR), `rail-tracker.md`, `location-history.md`

## Purpose
Let consignors and consignees see where their container is, from the QR on the LR or a
shared link, without a login.

## Rules
- **TRK-001** Every booking has two unguessable tokens (≥ 128 bits random each): the **booking link** `/t/b/<token>` and the **LR link** `/t/lr/<token>`. The older form `/t/<token>` keeps working as the booking link.
- **TRK-002** No login. The page shows: tenant name/wordmark, LR number, headline status, journey steps (First mile, Terminal, Rail, Last mile), container number, from → to (city), expected or actual delivery date, EWB valid until, last 6 updates with time and place, "Powered by FreightFlow".
- **TRK-003** The page never shows prices, GSTINs, invoice value, consignee contact, driver names or mobile numbers.
- **TRK-004** On rail it shows the last seen station and time (without the FNR). Rail-feed updates use the station event name ("Departed", "Passed", "Arrived"); the feed's "RR issued, loading complete" is shown as "Loaded on train", and the ops RR link as "Booked on train".
- **TRK-005** Works on a mobile screen (360 px wide) without horizontal scrolling.
- **TRK-006** The LR tab has "Copy LR link"; the booking header has "Copy booking link" and shows the booking QR.
- **TRK-007** Unknown token → "Tracking link not found" (404), no hint whether a booking exists.
- **TRK-008** Public endpoints are rate-limited per IP.
- **TRK-009** The **booking page** shows the whole journey, road and rail, as in TRK-002 and TRK-004.
- **TRK-010** The **LR page** shows only that LR's road legs: tenant name, LR number and current version, container, from → to (city), first-mile and last-mile status (Not started / On the road / At terminal / Delivered with time), EWB valid until, and road updates only (dispatch, terminal gate-in/out, delivery, manual road locations). It shows nothing about rail (no RR, FNR, train, station or rail ETA), and no truck numbers, prices, GSTINs, names or mobiles.

## Data and APIs touched
- `booking.tracking_token`, `lr.tracking_token`; API: `GET /public/track/{token}` (booking), `GET /public/track/lr/{token}` (LR); no auth, separate DTOs with only allowed fields.

## Out of scope (for now)
- Customer login, notifications (daily digest, push), branded domain.

## Test scenarios
### API integration
- **TRK-IT-01** Valid token → 200 with allowed fields only; JSON contains no GSTIN pattern, no `₹`/amount fields, no mobile numbers.
- **TRK-IT-02** Unknown token → 404; 100 rapid calls → 429.
- **TRK-IT-03** TRK-010 LR token of a booking on rail → road legs only; JSON contains no RR, FNR, station names of the rail route, truck numbers, GSTIN pattern or amounts. The LR token does not open the booking endpoint and vice versa.

### UI journeys
- **TRK-UI-01** *Customer checks their container*: Neha copies the booking link from the booking header → a fresh browser context (no session, phone viewport) opens it → sees "On the train", last station and expected delivery → no prices or GSTIN visible.
- **TRK-UI-02** *Consignee scans the LR*: Neha copies the LR link from the LR tab of a container on rail → a fresh phone context opens it → sees the LR number, first mile Delivered to terminal, last mile Not started → no train, RR or station shown.

## Decision log
- 2026-12-16: Public page, no login, for the first release.
- 2026-12-16: Rail-feed updates get their own public wording (TRK-004) so the same step is not shown twice as "Booked on train". *(changed without prior approval — pending review)*
- 2026-12-29: Handover 29 Dec (decision 21): two QR codes. Booking link = road and rail; LR link = that LR's road legs only. No prices, GSTINs or personal data on either (suggested in the handover, adopted).

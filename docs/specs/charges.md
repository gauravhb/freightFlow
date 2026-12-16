# Charges

**Status:** agreed (prototype)
**Rule prefix:** `CHG`
**Related:** `booking.md`, `lr.md`, `exceptions.md` (free time), `settings.md`

## Purpose
Show what a booking earns: all-in freight with a leg split, plus ground rent once free time runs out.

## Rules
- **CHG-001** Freight is entered per leg (first mile, rail, last mile); all-in = sum. Amounts in INR, stored as integer paise.
- **CHG-002** The LR shows road freight only (first mile + last mile, `LR-006`). The Charges tab shows all three legs and the all-in door-to-door amount.
- **CHG-003** Ground rent accrues per started day of terminal dwell beyond free time, at the tenant's daily rate, separately for origin and destination terminal.
- **CHG-004** The Charges tab lists freight legs, all-in, ground rent lines (terminal, hours over, days, amount), and total.
- **CHG-005** Changing freight after issue creates a new LR version (`LR-004`).
- **CHG-006** After POD, charges are final and read-only.

## Data and APIs touched
- Tables: `booking` (freight columns), computed ground rent; `tenant_settings` (free_time_hours, ground_rent_per_day).
- API: `GET /bookings/{id}/charges`, `PUT /bookings/{id}/charges` (freight).

## Out of scope (for now)
- Invoicing/billing, detention for trucks, GST on freight, finance role, pricing lock.

## Test scenarios
### API integration
- **CHG-IT-01** Dwell 75 h, free 48 h, ₹1,500/day → 2 days → ₹3,000.
- **CHG-IT-02** Change freight → new LR version with new all-in; after POD → 409.

### UI journeys
- **CHG-UI-01** *Before billing*: Neha opens a delivered container that waited at the destination terminal → Charges tab shows freight split, ground rent days and total.

## Decision log
- 2026-12-16: LR shows both all-in and leg split.

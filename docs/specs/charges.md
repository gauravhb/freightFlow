# Charges (retired)

**Status:** retired 29 Dec 2026 (handover decision 22: no finance views)
**Rule prefix:** `CHG` (no active rules)
**Related:** `booking.md` (BKG-004 freight entry), `lr.md` (LR-006 road freight), `exceptions.md` (EXC-006 dwell warning)

## Purpose
FreightFlow does not show leg-wise charges, detention or ground rent. This file stays so that old rule IDs
resolve and the decision is recorded.

## What remains elsewhere
- Freight is entered per leg at booking (`BKG-004`, stored in paise) and the LR prints road freight only (`LR-006`).
- Terminal dwell beyond free time is a warning exception only (`EXC-006`), with no amount.

## Removed rules
- CHG-001…CHG-006 (Charges tab, all-in view, ground rent, freight edit after issue, final after POD).

## Decision log
- 2026-12-16: LR shows both all-in and leg split.
- 2026-12-29: Retired per handover decision 22. Charges tab, `GET/PUT /bookings/{id}/charges`, ground-rent rate setting and ground-rent calculation removed. LR charges (decision 10) remain to be re-confirmed with Relink.

# Control tower

**Status:** agreed (prototype)
**Rule prefix:** `TWR`
**Related:** `exceptions.md`, `auto-extend.md`, `booking.md`

## Purpose
The home screen for operations: what is moving, what is about to expire, what needs a human.

## Rules
- **TWR-001** Header shows today's date (IST) and a New booking button.
- **TWR-002** Four counters: In transit (open bookings), EWB expiring in 24 h, Extension windows open, Need attention (exception count). Each opens the matching list.
- **TWR-003** "Containers by stage" bar and counts for the five open stages.
- **TWR-004** "Needs attention": top 5 exceptions with their action; "View all" → Exceptions.
- **TWR-005** "e-Way Bills expiring soon": next 5 open EWBs expiring within 36 h with auto-extend status; link → Auto-extend.
- **TWR-006** Numbers on the Control tower always agree with the lists they open.

## Screens and user actions
- `#tower` (`docs/screens/2-control-tower.png`).

## Data and APIs touched
- API: `GET /control-tower/summary` (counts, stage counts, top exceptions, expiring soon).

## Test scenarios
### API integration
- **TWR-IT-01** Seeded data → summary counts equal counts from `/bookings`, `/exceptions`, `/extensions/upcoming`.

### UI journeys
- **TWR-UI-01** *Morning glance*: Neha signs in → Control tower shows counters → clicks "Need attention" → Exceptions list has the same number → back → clicks an expiring EWB → lands on Auto-extend.
- **TWR-UI-02** *Tablet*: at 1024×768 the Control tower is usable without horizontal scrolling.

## Decision log
- 2026-12-16: Upload RR removed from the home page.

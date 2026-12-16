# Exceptions

**Status:** agreed (prototype)
**Rule prefix:** `EXC`
**Related:** `ewb.md`, `auto-extend.md`, `charges.md` (free time), `control-tower.md`

## Purpose
Operations works by exception: the system only asks for a human when something needs one.
Kept to three types for now.

## Rules
- **EXC-001** **Part B not updated** (red): EWB Part B mode/vehicle/RR differs from the container's current leg. Action: File Part B. Detail text: "EWB shows Road · <vehicle>, container is on Rail · <RR>" (mode written Road / Rail).
- **EXC-002** **Auto-extension failed** (red): the current expiry cycle's extension failed after retries. Action: Retry extension.
- **EXC-003** **Over free time** (amber): container dwell at a terminal exceeds tenant free time (default 48 h). Action: Acknowledge.
- **EXC-004** Exceptions are computed from current state; when the cause is fixed they disappear without manual closing.
- **EXC-005** Only **Over free time** can be acknowledged. Acknowledging hides it for that cause (key = type + booking + stage); a new cause raises it again. Part B and extension exceptions disappear only when fixed.
- **EXC-006** Each exception shows container, booking reference, detail text, and age (since when).
- **EXC-007** List ordered by type (as above) then oldest first; filter by type; count shown in the navigation.
- **EXC-008** Bulk acknowledge is available for Over free time.
- **EXC-009** Only open (not delivered) bookings produce exceptions.

## Screens and user actions
- `#exceptions` (`docs/screens/8-exceptions.png`); Control tower "Needs attention" shows the top 5.

## Data and APIs touched
- Tables: `exception_ack` (computed exceptions are not stored; acknowledgements are).
- API: `GET /exceptions?type=`, `POST /exceptions/ack` (one or many keys), action endpoints of the owning features.

## Out of scope (for now)
- EWB expiring/lapsed, location stale, RR portal alert, owners/assignment, notifications.

## Test scenarios
### API integration
- **EXC-IT-01** Rail Part B failure → `PARTB` exception listed; successful filing → gone.
- **EXC-IT-02** Dwell 49 h with free time 48 h → `DWELL`; ack → hidden; container moves to next terminal stage and exceeds again → shown again.
- **EXC-IT-03** Delivered booking → no exceptions.

### UI journeys
- **EXC-UI-01** *Working the queue*: Neha opens Exceptions from the nav count → sees the three types in order → fixes a Part B item via File Part B → acknowledges two Over free time items with bulk select → nav count drops accordingly and Control tower agrees.

## Decision log
- 2026-12-16: Limited to three types: Part B not updated, Auto-extension failed, Over free time. Owner labels removed (single persona).
- 2026-12-16: Part B detail text writes the mode as Road / Rail instead of ROAD / RAIL (EXC-001). *(changed without prior approval — pending review)*
- 2026-12-16: The Exceptions screen has no "Show resolved" switch (the prototype had one): acknowledged items are hidden by EXC-005 and fixed ones disappear by EXC-004, so there is nothing to show. Bulk selection is offered only on Over free time rows (EXC-008). *(changed without prior approval — pending review)*

# Bookings

**Status:** agreed (prototype)
**Rule prefix:** `BKG`
**Related:** `ewb.md` (fetch and transporter check), `lr.md` (LR issued on save), `rail-tracker.md` (rail stage), `exceptions.md` (Not assigned)

## Purpose
A booking is one container's door-to-door movement. It ties together invoice, EWB, LR,
RR and location, and moves through the journey stages until delivery.

## Rules
- **BKG-001** One booking = one container = one invoice = one EWB = one LR.
- **BKG-002** A new booking starts with the EWB number. FreightFlow fetches the EWB (see `ewb.md`). If the tenant is not the transporter, the booking is **blocked** with a clear message naming the consignor and the GSTIN to assign; no booking is saved. The attempt is recorded and listed as the exception "Not assigned" (`EXC-008`).
- **BKG-003** After a successful fetch, consignor, consignee, invoice, goods, HSN, distance and validity come from the EWB and are read-only.
- **BKG-004** The user enters: container number (ISO 6346, check digit validated), size (20/40), seal, gross weight, origin terminal, destination terminal, payment mode (PAID / TO PAY / BILLING), freight split (first mile, rail, last mile; all-in = sum), first-mile truck (vehicle no., driver name, driver mobile).
- **BKG-005** On save: Booking No. assigned, LR v1.0 issued (`lr.md`), Part B filed with the first-mile truck (`ewb.md`), stage = First mile. All in one transaction; if Part B filing fails, the booking is still saved and an exception is raised (`exceptions.md`).
- **BKG-006** Booking No. format `BKG-DDMMYY-NNNN`, sequence resets daily per tenant, gap-free.
- **BKG-007** Stages in order: `road1` First mile → `terminal` At origin terminal → `rail` On rail → `arrived` At destination terminal → `road2` Last mile → `delivered` Delivered. A stage never goes backwards.
- **BKG-008** Stage changes are driven by events: gate-in at origin (→ terminal), RR/FNR linked (→ rail), rake arrived (→ arrived), last-mile truck recorded at gate-out (→ road2), POD recorded (→ delivered).
- **BKG-009** Recording the last-mile truck creates a new LR version and files Part B for that truck before gate-out.
- **BKG-010** POD (received by, date/time, note) closes the booking: EWB closed for auto-extend, exceptions cleared, charges final.
- **BKG-011** Bookings list columns (as in the prototype): Container (size · Booking No. subtle), Route (terminals, consignor), Stage (leg bar + text), e-Way Bill (number + validity badge), LR (road; number + version), RR / FNR (rail; or "Not linked yet"). Invoice is searchable but not a column. Stage filter pills with counts.
- **BKG-012** Search matches container, invoice, EWB, LR, RR, FNR, consignor, consignee, truck number, Booking No.
- **BKG-013** In the list, clicking the LR opens the booking on the LR tab; clicking the RR (when linked) opens the Rail tab; clicking elsewhere opens the EWB tab. The tab is part of the URL.
- **BKG-014** Booking detail tabs: e-Way Bill | LR | Rail | Location history. The header shows "Copy booking link" and the booking QR (`TRK-006`).

## Screens and user actions
- `#bookings` list, `#new` new booking, `#b-<id>/<tab>` detail (`docs/screens/3-booking-detail.png`).

## Data and APIs touched
- Tables: `booking`, `container`, `booking_event`, `number_sequence`.
- API: `GET /bookings`, `POST /bookings`, `GET /bookings/{id}`, `POST /bookings/{id}/gate-in`,
  `POST /bookings/{id}/last-mile`, `POST /bookings/{id}/pod`.

## Edge cases
- Same EWB used for a second open booking → rejected.
- Same container in two open bookings → rejected.
- Origin = destination terminal → rejected.

## Out of scope (for now)
- Several containers or invoices per booking; rail-first bookings; customs references.

## Test scenarios
### API integration
- **BKG-IT-01** Create booking with assigned EWB (GSP mock) → 201; rows in booking, container, lr_version (v1.0), ewb_partb (truck), audit_log; Booking No. matches format.
- **BKG-IT-02** EWB with other transporter → 422 with message; no booking rows written, one `booking_block` row (listed as Not assigned).
- **BKG-IT-03** Two bookings same day → `-0001`, `-0002`; next IST day → `-0001` (move clock).
- **BKG-IT-04** Invalid container check digit, duplicate EWB, duplicate open container → 422.
- **BKG-IT-05** Full lifecycle through the API: gate-in → RR link → arrival (rail mock) → last mile → POD; stage and LR versions correct at each step.
- **BKG-IT-06** Tenant B cannot list or open tenant A's bookings.

### UI journeys
- **BKG-UI-01** *Booking a new container*: Neha clicks New booking on the Control tower → enters EWB → sees consignor/invoice filled from the EWB and "Relink is the transporter" → fills container, terminals, freight, truck → creates → lands on the booking with LR v1.0 → finds it in Bookings by container number.
- **BKG-UI-02** *Wrong transporter*: Neha enters an EWB naming another transporter → sees the blocking message with the GSTIN to assign → cannot continue.
- **BKG-UI-03** *Following a container to delivery*: from Bookings she opens a container → records gate-in → links RR/FNR → (clock moves, rake arrives) → records last-mile truck → LR shows v1.1 → records POD → booking shows Delivered and disappears from Control tower counts.
- **BKG-UI-04** *Shortcuts*: from the Bookings list, click LR → LR tab opens; back; click RR → Rail tab opens; reload keeps the tab.

## Decision log
- 2026-12-16: 1 container = 1 invoice = 1 EWB = 1 booking. Internal Booking No. `BKG-DDMMYY-NNNN`, kept subtle.
- 2026-12-16: No workaround or chase workflow when the tenant is not the transporter: block.
- 2026-12-16: BKG-011 columns aligned with the prototype list (invoice dropped as a column, EWB validity shown as a badge, LR version added). *(changed without prior approval — pending review)*
- 2026-12-16: There is no "Record arrival" button: arrival at the destination terminal comes only from the rail feed (RAIL-007). *(changed without prior approval — pending review)*
- 2026-12-16: The New booking screen shows the two sandbox EWB numbers ("you are transporter" / "other transporter") only while the GSP mode is Sandbox. *(changed without prior approval — pending review)*
- 2026-12-29: Handover 29 Dec (decision 22): Charges tab removed; freight is still entered at booking (BKG-004) and printed on the LR as road freight. A blocked attempt (BKG-002) is recorded and listed as "Not assigned" (`EXC-008`). Still one container per booking.

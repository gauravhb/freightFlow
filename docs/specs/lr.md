# Lorry receipt (LR)

**Status:** agreed (prototype)
**Rule prefix:** `LR`
**Related:** `booking.md` (issued on booking save), `public-tracking.md` (QR target), `settings.md` (format, terms)

## Purpose
The LR is the tenant's contract of carriage for the two truck legs of a booking. It is
issued once, revised as versions, and can be downloaded as PDF or printed.

## Rules
- **LR-001** The LR covers **only the two truck legs**: first mile (consignor → origin terminal) and last mile (destination terminal → consignee). **No rail information (RR, FNR, rake) appears on the LR.**
- **LR-002** LR number format `RLM/<FY>/MMB/NNNNNN` (e.g. `RLM/26-27/MMB/000372`): six-digit running number per tenant, reset each 1 April, gap-free. Format comes from tenant settings.
- **LR-003** LR v1.0 is issued when the booking is created.
- **LR-004** An issued version is never edited. A change (last-mile truck, seal, remarks) creates the next version: v1.1, v1.2… The LR number never changes.
- **LR-005** Older versions stay viewable and are stamped **SUPERSEDED**.
- **LR-006** LR content: tenant header (name, GSTIN, address, contact), LR number, version, date, consignor and consignee, from/to, container no., size, seal, weight, invoice no. and value, goods, EWB number and validity at issue, first-mile truck/driver, last-mile truck/driver (or "to be assigned"), packages, goods, actual/charged weight, **road freight only** (first mile + last mile, with the Leg 1 / Leg 2 split; no rail freight), declared value, insurance "At owner's risk", remarks, payment mode, terms, signature blocks, QR code with the LR link, "Powered by FreightFlow".
- **LR-007** The QR encodes the public **LR link** (`TRK-010`), which shows only this LR's road legs.
- **LR-008** **Download PDF** produces one A4 page, one copy, file name = LR number with `/` → `-`, plus `-vX` for a superseded version.
- **LR-009** **Print** prints only the LR document, A4, 10 mm margins.
- **LR-010** The PDF is generated on the server from the stored version, so the same version always gives the same document.

## Screens and user actions
- Booking detail → LR tab (`docs/screens/6-lr.png`): version pills, Download PDF, Print, Copy LR link.
- Sample output: `docs/screens/sample-LR-RLM-26-27-MMB-000372.pdf`.

## Data and APIs touched
- Tables: `lr` (number, booking), `lr_version` (append-only JSON snapshot + change note), `number_sequence`.
- API: `GET /bookings/{id}/lr`, `GET /bookings/{id}/lr/versions/{v}`, `GET /bookings/{id}/lr/versions/{v}/pdf`.
  Versions are created by booking actions (last mile, seal change).

## Edge cases
- 31 March → 1 April IST boundary: first LR after midnight on 1 April gets FY `27-28` and `000001`.
- Two bookings saved at the same moment never get the same or a skipped number.

## Out of scope (for now)
- Multiple copy types (consignor/consignee/driver copies) – one copy only.
- Tenant logo (text wordmark until supplied).

## Test scenarios
### API integration
- **LR-IT-01** Booking created → `lr_version` v1.0 exists; number matches format and is next in sequence.
- **LR-IT-02** Last-mile recorded → v1.1 created, v1.0 unchanged byte-for-byte; GET versions lists both, v1.0 marked superseded.
- **LR-IT-03** PDF endpoint → `application/pdf`, one page, contains LR number, container, both trucks, and no RR/FNR text.
- **LR-IT-04** 20 concurrent bookings → 20 distinct consecutive LR numbers, no gaps.
- **LR-IT-05** Clock at 1 April 00:05 IST → number restarts at `000001` with new FY.

### UI journeys
- **LR-UI-01** *Sending the LR to a customer*: Neha finds a container from Bookings → clicks its LR → LR tab opens → checks there is no rail info → Download PDF → a PDF named after the LR number is saved.
- **LR-UI-02** *Last-mile change shows in the LR*: Neha records the last-mile truck on a booking at destination → LR tab shows v1.1 with the new truck → switches to v1.0 → sees SUPERSEDED and "to be assigned".
- **LR-UI-03** *Print*: clicking Print opens print with only the LR document (print media check).

## Decision log
- 2026-12-16: LR covers only the two truck legs; no rail info on the LR.
- 2026-12-16: One copy per PDF. "Consignor copy" label removed.
- 2026-12-16: Format `RLM/26-27/MMB/NNNNNN` by default, to be confirmed with Relink.
- 2026-12-16: LR freight shows the road legs only (as in the prototype); the all-in including rail is on the Charges tab.
- 2026-12-16: Code aligned to LR-006: an LR without a last-mile truck now prints "To be assigned" (it printed "To be added (new revision)"). Spec unchanged. *(changed without prior approval — pending review)*
- 2026-12-29: Handover 29 Dec: LR QR now opens the LR page (road legs only, LR-007). Freight is no longer changed after issue (Charges tab removed, decision 22). What freight a road-only LR prints stays as LR-006 until Relink's final LR format.

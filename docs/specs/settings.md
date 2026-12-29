# Settings

**Status:** agreed (prototype)
**Rule prefix:** `SET`
**Related:** `auth.md`, `lr.md`, `exceptions.md`, `ewb.md`

## Purpose
Tenant-level configuration that the other features read.

## Rules
- **SET-001** Numbering: Booking No. format (shown, fixed `BKG-DDMMYY-NNNN`), LR number format (prefix, service line), with live example.
- **SET-002** LR terms and conditions text (max 2,000 characters), printed on new LR versions only.
- **SET-003** Operations: terminal free time in hours (1–720, default 48; drives the Dwell warning only), alert recipients (emails).
- **SET-004** Sign-in: switches for Username/password and Mobile OTP; at least one must stay on.
- **SET-005** e-Way Bill filing: GSP provider name, mode (Sandbox/Live), tenant GSTIN (read-only), credentials status (supplied / not supplied). Credentials are write-only.
- **SET-006** Auto-extend default for new bookings (on by default).
- **SET-007** Saving records an audit entry with changed fields (not secret values).
- **SET-008** Changes apply going forward; existing LR versions are not changed.
- **SET-009** Settings are for Admins only (`AUTH-012`).
- **SET-010** Rail tracking via ULIP/FOIS: on/off switch (default off) and polling interval in minutes (default 30, allowed 15–240), per tenant (`ULIP-002`, `ULIP-003`). Shown only when the deployment has ULIP credentials.

## Data and APIs touched
- Table: `tenant_settings`, `tenant_secret` (encrypted). API: `GET /settings`, `PUT /settings`, `PUT /settings/gsp-credentials`.

## Out of scope (for now)
- Logo upload and colours, terminal master editing, user management screens.

## Test scenarios
### API integration
- **SET-IT-01** Update free time to 24 → dwell exception appears for a container at 30 h.
- **SET-IT-02** Turning off both sign-in methods → 422.
- **SET-IT-03** GET settings never returns credentials.
- **SET-IT-04** SET-009 Ops staff → 403 on GET and PUT.
- **SET-IT-05** SET-010 interval 10 or 300 → 422; 45 saved and returned; switch stored per tenant (tenant B unchanged).

### UI journeys
- **SET-UI-01** *Tightening free time*: Neha opens Settings → sets free time 24 h → saves → Exceptions shows a new Over free time item for a container at the terminal for 30 h.
- **SET-UI-02** *New terms*: Neha edits terms → saves → records last-mile truck on a booking → LR v1.1 shows the new terms; v1.0 keeps the old.

## Decision log
- 2026-12-16: Both sign-in methods can be switched off per tenant; one must remain.
- 2026-12-29: Handover 29 Dec: ground rent removed (decision 22) and customer daily digest parked; Settings is Admin only.
- 2026-12-29: SET-010 added for the ULIP/FOIS switch and per-tenant polling interval (GHB).

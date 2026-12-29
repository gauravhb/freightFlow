# Sign-in and users

**Status:** agreed (prototype)
**Rule prefix:** `AUTH`
**Related:** `settings.md` (sign-in methods can be switched off), `docs/architecture/overview.md` (tenancy)

## Purpose
Let tenant users sign in securely by password or mobile OTP, and keep every user inside
their own tenant's data.

## Rules
- **AUTH-001** A user signs in with username + password.
- **AUTH-002** A user signs in with mobile number + 6-digit OTP sent by SMS (WhatsApp optional later).
- **AUTH-003** An OTP is valid for 5 minutes, single use; at most 5 wrong attempts, then the user waits 15 minutes.
- **AUTH-004** A tenant admin can switch either sign-in method off in Settings; a switched-off method is rejected by the API, not only hidden in the UI.
- **AUTH-005** Passwords are stored as a strong one-way hash (bcrypt/argon2), never in plain text or logs.
- **AUTH-006** A signed-in session belongs to exactly one tenant; every API call is evaluated in that tenant's context.
- **AUTH-007** Two roles: **Ops staff** (`OPS`) and **Admin** (`ADMIN`). Admin can do everything Ops staff can, plus Settings (including sign-in methods and GSP credentials). The top bar shows the user's name and role.
- **AUTH-008** Sign out ends the session on the server.
- **AUTH-009** Password reset is by a one-time link or OTP to the user's registered mobile/email.
- **AUTH-010** Sign-in screen shows FreightFlow branding; after sign-in the app shows the tenant's name and GSTIN.
- **AUTH-011** Session lasts 12 hours of inactivity at most.
- **AUTH-012** Settings endpoints answer **403** to Ops staff, and the Settings menu item is not shown to them. All other features are open to both roles.

## Screens and user actions
- Login (`prototype/index.html#login`, `docs/screens/1-login.png`): Password tab and Mobile OTP tab.
- Top bar after sign-in: user name and role, e.g. "Neha Kulkarni · Admin", Sign out.

## Data and APIs touched
- Tables: `tenant`, `app_user`, `otp_challenge`, `user_session` (or Spring Session table).
- API: `POST /auth/login`, `POST /auth/otp/send`, `POST /auth/otp/verify`, `POST /auth/logout`,
  `POST /auth/password/reset-request`, `POST /auth/password/reset`, `GET /me`.

## Edge cases
- While there is one shared address, usernames and mobile numbers are unique across all tenants (the tenant comes from the user). Revisit when tenant addresses arrive.
- OTP requested repeatedly: throttle to 1 per 30 s and 5 per hour per number.

## Out of scope (for now)
- Customer logins (public tracking page has no login).
- Further roles (booking desk, finance), user management screens and platform admin console.
- Tenant-specific web address (`relink.<domain>`).

## Test scenarios
### API integration
- **AUTH-IT-01** Correct password → 200 and session cookie; wrong password → 401, no session.
- **AUTH-IT-02** OTP send → stored hashed challenge; verify with right code → session; reuse same code → 401.
- **AUTH-IT-03** Six wrong OTPs → locked for 15 minutes (move test clock).
- **AUTH-IT-04** Password method switched off for tenant → login call rejected with 403.
- **AUTH-IT-05** Session of tenant A calling a tenant B booking id → 404 (not 403, do not leak existence).
- **AUTH-IT-06** Logout → the same cookie gets 401 afterwards.
- **AUTH-IT-07** AUTH-012 Ops staff: GET/PUT `/settings` → 403, bookings → 200; Admin: settings → 200.

### UI journeys
- **AUTH-UI-01** *Start of the day*: Neha opens the app → signs in with password → lands on Control tower → sees Relink's name and GSTIN in the header → signs out → is back on the login screen and the back button does not reveal data.
- **AUTH-UI-02** *On the move, OTP*: Neha chooses Mobile OTP → enters number → enters code from the mock SMS outbox → lands on Control tower.
- **AUTH-UI-03** *Ops staff day*: Rahul (Ops staff) signs in → sees "Ops staff" in the top bar → no Settings in the menu → opening `/settings` directly shows "Admins only" → can still open bookings.

## Decision log
- 2026-12-16: Single persona "Relink Operations" with all features; role picker and "View as" removed.
- 2026-12-16: Both sign-in methods required; each can be switched off per tenant.
- 2026-12-16: One shared address for now, so usernames and mobiles are unique platform-wide.
- 2026-12-29: Handover 29 Dec: two roles, Ops staff and Admin (AUTH-007, AUTH-012). Demo users: Neha Kulkarni = Admin, Rahul Patil = Ops staff (placeholder names/mobiles until Relink supplies users). Tenant subdomain still out of scope (one shared address).

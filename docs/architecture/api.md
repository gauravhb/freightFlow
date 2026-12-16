# API

REST + JSON under `/api/v1`. Session cookie auth (`HttpOnly`, `SameSite=Lax`); writes accept only `application/json`, which
together block cross-site request forgery without a separate CSRF token. All endpoints except `/auth/*` and `/public/*` need a session
and are scoped to the session's tenant. Errors: `application/problem+json` with `code`.

| Method | Path | Spec |
|---|---|---|
| POST | `/auth/login` | AUTH |
| POST | `/auth/otp/send`, `/auth/otp/verify` | AUTH |
| POST | `/auth/logout` | AUTH |
| GET | `/me` → `{user, tenant, now}`; `now` is the server's business clock, so screens agree with it (and with the test clock) | AUTH |
| GET | `/bookings?q=&stage=` (rows include `lrNo`, `lrVersion`, `rrNo`, `fnr`, `ewbExpiresAt`; `stage=open` = all not delivered) | BKG |
| POST | `/ewb/fetch` `{ewbNo}` | EWB, BKG |
| POST | `/bookings` | BKG |
| GET | `/bookings/{id}` | BKG (includes ewb, lr summary, rail, charges) |
| POST | `/bookings/{id}/gate-in` | BKG |
| POST | `/bookings/{id}/last-mile` `{vehicle, driver, mobile}` | BKG, LR, EWB |
| POST | `/bookings/{id}/pod` `{receivedBy, note}` | BKG |
| GET | `/bookings/{id}/lr` | LR |
| GET | `/bookings/{id}/lr/versions/{v}/pdf` | LR |
| POST | `/bookings/{id}/ewb/partb` | EWB (file pending) |
| POST | `/bookings/{id}/ewb/extend` | EXT (manual / retry) |
| PATCH | `/bookings/{id}/ewb` `{autoExtend}` | EXT |
| GET | `/extensions/upcoming`, `/extensions/log` | EXT |
| POST | `/extensions/run` | EXT |
| PUT | `/bookings/{id}/rail` `{rrNo, fnr}` | RAIL |
| GET | `/rail/tracker?status=&q=` | RAIL |
| GET/POST | `/bookings/{id}/locations` | LOC |
| GET | `/bookings/{id}/charges`, PUT freight | CHG |
| GET | `/exceptions?type=` | EXC |
| POST | `/exceptions/ack` `{keys:[...]}` | EXC |
| GET | `/control-tower/summary` | TWR |
| GET/PUT | `/settings` | SET |
| GET | `/public/track/{token}` | TRK (no auth) |

Test-only (profile `e2e`, never in production):
- `POST /api/test/reset {seed}`: wipe data, recreate Relink and Acme, clock to 16 Dec 2026 17:40 IST; `seed: true` also loads the demo timeline.
- `GET /api/test/clock`, `POST /api/test/clock {at}`, `POST /api/test/clock/advance {hours, minutes, runJobs}`: with `runJobs` (default) the scheduled jobs run every 15 minutes on the way.
- `POST /api/test/jobs/{auto-extend|part-b-retry|rail-poll|snapshot}`: run a job now.
- `POST /api/test/gsp/fail {op, kind, times, ewbNo}`: make the next GSP calls fail (TRANSIENT or REJECT).
- `GET /api/test/sms/last?mobile=`: last OTP sent to a mobile (mock SMS outbox).

## Decision log
- 2026-12-16: `/me` also returns `now`, the server's business clock, so screens (EWB badges, windows, exception age) agree with the server and with the test clock. *(changed without prior approval — pending review)*
- 2026-12-16: Booking list rows carry `lrVersion` so the list can show the LR version under the LR number, as the prototype does. *(changed without prior approval — pending review)*
- 2026-12-16: Test-only endpoints finalised as listed above (replaces the planned `/api/test/mocks`). *(changed without prior approval — pending review)*

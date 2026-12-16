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
| GET | `/bookings?q=&stage=` | BKG |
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

Test-only (profile `e2e`, never in production): `GET/POST /api/test/clock` (read / move the
clock), `POST /api/test/reset` (reseed demo data), `POST /api/test/mocks` (set GSP/rail mock
behaviour), `POST /api/test/jobs/{name}` (run a job now).

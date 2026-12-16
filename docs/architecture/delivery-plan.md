# Delivery plan

Branch `initial-dev`. Each step: spec check → code → rule tests → API ITs → UI journeys → push.

1. **Walking skeleton**: Maven + Vite projects, Flyway baseline, tenant + user seed, sign-in (password + OTP with log SMS), app shell with navigation, Testcontainers and Playwright harness, test clock.
2. **Bookings + EWB fetch + LR v1.0**: new booking flow with GSP mock, transporter block, numbering, first-mile Part B, bookings list/search, booking detail tabs.
3. **LR**: versions, PDF, print, QR, last-mile → v1.1.
4. **Rail**: RR/FNR link, rakes, rail mock feed + poll, Rail tracker, arrival.
5. **Auto-extend**: engine, window maths, log, manual retry, Auto-extend screen.
6. **Location history**: events, precedence, 21:00 snapshot with catch-up.
7. **Exceptions + Control tower**: the three types, ack/bulk, summary.
8. **Charges, Settings, Public tracking**.
9. **Packaging**: single jar with SPA, Dockerfile, docker-compose (Caddy + app + Postgres), backup script, README for deploy.

Later: live GSP, eT-RR upload, FOIS/ULIP feed, notifications, more roles, tenant subdomains.

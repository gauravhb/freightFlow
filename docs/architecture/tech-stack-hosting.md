# Tech stack and hosting

## Stack
| Layer | Choice |
|---|---|
| Backend | Java 21, Spring Boot 3 (Web, Security, JDBC, Validation), Maven |
| Data access | Spring `JdbcClient` with plain SQL (explicit, easy for agents to read and test) |
| Database | PostgreSQL 16, Flyway migrations |
| Jobs | Spring `@Scheduled` + DB unique constraints for idempotency |
| PDF / QR | openhtmltopdf (HTML → PDF), ZXing (QR) |
| Frontend | React 19 + TypeScript + Vite, React Router, TanStack Query, plain CSS ported from the prototype (Beige + Olive palette) |
| Tests | JUnit 5, AssertJ, Spring Boot Test, Testcontainers (PostgreSQL), Playwright |

## Packaging
The Vite build is copied into the Spring Boot jar (`static/`), so **one jar serves the app and
the API** on one origin (no CORS). A Dockerfile builds frontend and backend in stages.

## Hosting (start small)
- One Linux VM, 2 vCPU / 4 GB RAM is plenty for 1,000–3,000 containers a month.
- `docker compose`: `caddy` (automatic HTTPS) → `app` (the jar) → `postgres` (volume on disk).
- Nightly `pg_dump` to object storage (Cloudflare R2 or similar), 14 days kept.
- Options, cheapest first: Oracle Cloud Always Free ARM VM (free, sign-up can be fiddly) →
  Hetzner / Contabo (~€4–6/month) → DigitalOcean / AWS Lightsail (~US$6–12/month).
  Data does not have to stay in India (decided 2026-12-16).
- One shared address for now (no tenant subdomains).

## Configuration (environment variables)
`DB_URL`, `DB_USER`, `DB_PASSWORD`, `FF_SECRET_KEY` (credential encryption), `FF_PUBLIC_BASE_URL`
(tracking links and LR QR codes), `FF_BOOTSTRAP_PASSWORD` (first user, first start only),
`FF_JOBS_ENABLED` (scheduled jobs, default on), `COOKIE_SECURE` (true behind HTTPS),
`SPRING_PROFILES_ACTIVE` (`e2e` only for tests). The GSP, rail and SMS adapters are mocks only for
now; adapter switches will be added with the first real provider.

## Deployment files
`Dockerfile` (node → maven → JRE, runs as a non-root user), `deploy/docker-compose.yml`,
`deploy/Caddyfile`, `deploy/.env.example`, `deploy/backup.sh`.

## Decision log
- 2026-12-16: React 19 (current release) instead of React 18. *(changed without prior approval — pending review)*
- 2026-12-16: Adapter switches `FF_ADAPTERS_*` not added yet: mocks are the only adapters until a provider is chosen. *(changed without prior approval — pending review)*

# Tech stack and hosting

## Stack
| Layer | Choice |
|---|---|
| Backend | Java 21, Spring Boot 3 (Web, Security, JDBC, Validation), Maven |
| Data access | Spring `JdbcClient` with plain SQL (explicit, easy for agents to read and test) |
| Database | PostgreSQL 16, Flyway migrations |
| Jobs | Spring `@Scheduled` + DB unique constraints for idempotency |
| PDF / QR | openhtmltopdf (HTML → PDF), ZXing (QR) |
| Frontend | React 18 + TypeScript + Vite, React Router, TanStack Query, plain CSS ported from the prototype (Beige + Olive palette) |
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
`DB_URL`, `DB_USER`, `DB_PASSWORD`, `FF_SECRET_KEY` (credential encryption),
`FF_ADAPTERS_GSP=mock`, `FF_ADAPTERS_RAIL=mock`, `FF_ADAPTERS_SMS=mock|log`, `SPRING_PROFILES_ACTIVE`.

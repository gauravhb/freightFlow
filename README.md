# FreightFlow

Multi-tenant SaaS for road–rail–road container operators in India: e-Way Bill compliance on
autopilot (Part B updates, auto-extension), lorry receipts and rail visibility. First tenant:
Relink Logistics and Multimodal Pvt Ltd.

- Product rules: `docs/specs/` (one spec per feature) and `docs/product/glossary.md`.
- Architecture, API, data model, testing: `docs/architecture/`.
- Guide for coding agents: `AGENTS.md`.

## Layout

| Path | What |
|---|---|
| `backend/` | Java 21, Spring Boot 3, PostgreSQL 16 (Flyway). Serves the API and the built frontend. |
| `frontend/` | React + TypeScript + Vite. `npm run build` writes into the backend's `static/`. |
| `e2e/` | Playwright user journeys against the full stack. |
| `deploy/` | Docker Compose for one VM: Caddy (HTTPS) → app → PostgreSQL, plus a backup script. |
| `prototype/` | The clickable HTML demo shown to the client (reference only). |

## Run locally

Needs Java 21, Maven, Node 22 and Docker.

```bash
docker run -d --name ff-db -e POSTGRES_DB=freightflow -e POSTGRES_USER=freightflow -e POSTGRES_PASSWORD=freightflow -p 5432:5432 postgres:16-alpine
```

```bash
cd frontend && npm ci && npm run build
```

```bash
cd backend && mvn package -DskipTests && java -jar target/freightflow.jar
```

Open http://localhost:8080 and sign in as `neha` with the bootstrap password
(`FF_BOOTSTRAP_PASSWORD`, default `relink@123` for local use only).

Rail station events come from ops typing them (or the eT-RR upload) by default. `FF_RAIL_FEED=mock`
switches on the simulated rail feed; use it only for demos and tests (`none` is the production default).

For frontend work, `cd frontend && npm run dev` serves on http://localhost:5173 and proxies `/api`
to the backend on 8080.

To see the demo data (26 containers, 25 Nov → 16 Dec 2026), start the jar with
`--spring.profiles.active=e2e` and call:

```bash
curl -X POST -H 'Content-Type: application/json' -d '{"seed":true}' http://localhost:8080/api/test/reset
```

The `e2e` profile adds test-only endpoints and a movable clock. Never use it in production.

## Tests

```bash
cd backend && mvn verify
```

Runs unit tests and API integration tests against a real PostgreSQL 16 (Testcontainers; Docker must be running).

Once per machine, install the Playwright browser:

```bash
cd e2e && npm ci && npx playwright install chromium
```

Then start the stack and run the journeys:

```bash
cd e2e && ./run-stack.sh && npx playwright test --trace off
```

Starts PostgreSQL and the jar with the `e2e` profile, then runs the user journeys. Add `--headed` to watch the
browser or `--ui` for Playwright's step-by-step viewer. `./run-stack.sh stop` stops it.

## Deploy (one small VM)

1. A Linux VM with Docker (2 vCPU / 4 GB is plenty) and a DNS name pointing at it.
2. Copy the repository to the VM, then:

```bash
cd deploy && cp .env.example .env
```

3. Edit `.env`: domain, database password, `FF_SECRET_KEY` (long random; never change it once set) and the first user's password.
4. Start everything; Caddy fetches the HTTPS certificate:

```bash
docker compose up -d --build
```

5. Nightly backup, 14 days kept (set `RCLONE_REMOTE` to copy off the VM):

```bash
crontab -e   # add: 30 2 * * * /path/to/freightFlow/deploy/backup.sh
```

The GSP (e-Way Bill), rail feed and SMS are mock adapters for now; real providers plug in behind
the same interfaces when chosen.

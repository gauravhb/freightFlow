# Testing

**Goal:** before a feature is called done, prove it works the way it will in production –
through the real API with a real database, and through the real UI the way a user works.

## Layers (all three required per feature)

### 1. Rule tests (fast)
- JUnit tests for pure logic: validity and window maths, numbering, precedence, RR document number.
- Test name starts with the spec rule ID: `@DisplayName("EXT-003 new validity is 1 day per 200 km, min 1")`.

### 2. API integration tests (real backend + real PostgreSQL)
- Spring Boot starts on a random port against **PostgreSQL 16 in a container**
  (Testcontainers, one container reused for the whole run). Flyway migrates it like production.
- Tests call the HTTP API with a real session (sign in first), then assert on:
  the response **and** the rows in the database (via `JdbcClient`).
- Outside systems use the mock adapters, controlled per test (`MockGsp.failNext(...)`).
- Time is moved with the test clock bean, never `Thread.sleep`.
- Each test creates its own data (or resets) so tests do not depend on order.
- Every feature includes a **tenant isolation** test (tenant B cannot see/change tenant A data).
- Named after the spec's `XXX-IT-nn` scenarios. Class per feature: `<Feature>ApiIT`.
- Run: `cd backend && mvn verify` (unit + IT).

Alternative if Docker-in-tests is not available: a Docker Compose test stack
(`postgres` service) and the same tests pointed at it with `-Dff.test.db=external`.

### 3. UI journey tests (Playwright, full stack)
- Stack: the built app jar with profile `e2e` (movable clock, demo seed, test endpoints) +
  PostgreSQL. Playwright drives Chromium.
- Each test is a **user journey** from the spec's `XXX-UI-nn` scenario: sign in, find the
  container the way Neha would (search, list, control tower), act, then check the result
  shows up **everywhere it should** (booking tab, control tower count, exception list,
  public tracking page) – not just that a form saved.
- Select elements by role and visible text (`getByRole('button', {name:'Download PDF'})`),
  as a user sees them; add `data-testid` only when text is ambiguous.
- Time-based journeys call `POST /api/test/clock` to move time and `/api/test/jobs/...` to run a job.
- Each test starts from `POST /api/test/reset` (known seed).
- Screenshots and traces only on failure.
- Run: `cd e2e && ./run-stack.sh` (PostgreSQL 16 in Docker + the jar with profile `e2e`), then
  `npx playwright test --trace off`. Stop with `./run-stack.sh stop`.
- Demo seed: `DemoSeeder` replays the prototype's 26 containers (25 Nov → 16 Dec 2026 17:40 IST)
  through the real services, with the jobs running every 30 minutes, so seeded rows are what
  production would have stored. It ends with 5 exceptions: 1 Part B gap, 1 failed extension,
  3 over free time.
- Journeys that need exact timing create their own containers through the API after a reset
  without seed (for example EWBs that expire tonight), then act through the UI.

## Definition of done for a feature
1. Every rule ID in the spec has at least one test that names it.
2. All `-IT-` and `-UI-` scenarios in the spec exist as tests and pass.
3. `mvn verify` and `npx playwright test` are green for the whole repo.
4. The report lists test counts per layer and anything skipped.

## Decision log
- 2026-12-16: e2e stack, test endpoints and the demo seed defined as above. *(changed without prior approval — pending review)*

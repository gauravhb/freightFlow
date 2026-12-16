# <Feature name>

**Status:** draft | agreed | built
**Rule prefix:** `XXX` (used in rule IDs and test names)
**Related:** `<other-spec>.md` (why)

## Purpose
Two or three lines: what problem this feature solves and for whom.

## Rules
Each rule is one testable statement. Never reuse a retired ID.

- **XXX-001** …
- **XXX-002** …

## Screens and user actions
What the user sees and can do. Reference the prototype screen (`prototype/index.html#<route>`)
or screenshot (`docs/screens/...`).

## Data and APIs touched
Short list; detail lives in `docs/architecture/data-model.md` and `docs/architecture/api.md`.

## Edge cases
- …

## Out of scope (for now)
- …

## Test scenarios
Every rule must be covered. Name tests after rule IDs.

### API integration (real backend + real PostgreSQL, outside systems mocked)
- **XXX-IT-01** Given … when `POST /api/v1/...` … then response … and the database holds …

### UI journeys (Playwright, full stack)
Write these as a user's real path through the product, not single CRUD checks.
- **XXX-UI-01** *<Journey name>*: Neha signs in → … → … → sees … on … .

## Decision log
- YYYY-MM-DD: …

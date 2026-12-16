# FreightFlow – notes for Claude

@AGENTS.md

AGENTS.md above is the shared guide for all coding agents: repo map, feature index,
the spec-first workflow and the testing rules. Follow it for every task.

## Claude-specific rules

### Git branches
- Never create or push branches named `claude/...`.
- Name every branch after the feature it contains, e.g. `feature/<short-feature-name>` (or `fix/<name>`).
- If a session starts on a `claude/...` branch, move the work to a feature-named branch before pushing.

### Working style
- The user wants a plan of action and a confirmation before any work is done. Ask
  clarifying questions when something is unclear.

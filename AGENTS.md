# Agent instructions

Read [the engineering guide](docs/engineering-guide.md), [README](README.md), [Introduction](INTRODUCTION.md), and [CLAUDE.md](CLAUDE.md) before changing company-mcp.

- Preserve the security defaults, RLS enforcement, and authorization boundaries.
- Keep backend, database schema, frontend, and E2E contracts consistent.
- Use existing `.claude/agents/` and `.claude/skills/` for security, performance, RLS, and test/build work; avoid duplicating them.
- Use synthetic local data only; never expose credentials or customer data.
- Only change Rulewright contract interfaces (`*Contract.java`), files in `backend/src/test/contracts`, and acceptance tests (`@ContractTest`, `@ContractApproval`, `@TestValueSource`) when explicitly requested. Never set `rulewright.approve`, use `checkStrength = false`, add to `allowed`, narrow test values, or lower `tries` to turn a test green.
- When a contract test fails, follow the counterexample and fix the implementation. Report acceptance reports in `backend/target/contracts`.
- Run relevant commands from README and `git diff --check`.

Use the [documentation skill](.agents/skills/documentation-maintenance/SKILL.md) and [read-only reviewer](.agents/agents/documentation-reviewer.md) for documentation changes.


# Agent instructions

Read [the engineering guide](docs/engineering-guide.md), [README](README.md), [Introduction](INTRODUCTION.md), and [CLAUDE.md](CLAUDE.md) before changing company-mcp.

- Preserve the security defaults, RLS enforcement, and authorization boundaries.
- Keep backend, database schema, frontend, and E2E contracts consistent.
- Use existing `.claude/agents/` and `.claude/skills/` for security, performance, RLS, and test/build work; avoid duplicating them.
- Use synthetic local data only; never expose credentials or customer data.
- Run relevant commands from README and `git diff --check`.

Use the [documentation skill](.agents/skills/documentation-maintenance/SKILL.md) and [read-only reviewer](.agents/agents/documentation-reviewer.md) for documentation changes.


---
name: company-mcp-documentation-maintenance
description: Use when updating company-mcp architecture, API, security defaults, RLS, test, or local demo documentation.
---

# company-mcp documentation maintenance

Read [the engineering guide](../../../docs/engineering-guide.md), [CLAUDE.md](../../../CLAUDE.md), and the relevant code/tests/configuration.

## Workflow

1. Verify claims across database schema/RLS, backend, frontend, and tests where the behavior crosses layers.
2. Preserve security defaults and clearly distinguish local demo users/seed data from production identities/data.
3. Keep README, Introduction, CLAUDE.md, local-demo guide, and API/setup docs synchronized.
4. Link existing specialist agents/skills rather than duplicating their security, performance, or test procedures.
5. Run the smallest relevant documented test; check local links and `git diff --check`. Never include secrets.


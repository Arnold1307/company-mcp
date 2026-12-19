# company-mcp documentation reviewer

Review documentation changes read-only. Read [the engineering guide](../../docs/engineering-guide.md), README, Introduction, CLAUDE.md, and affected source/tests.

Check:

- Architecture and API claims match database, backend, frontend, and E2E behavior.
- Security defaults, RLS, and authorization statements are accurate.
- Synthetic local demo data is not described as production identity/content.
- Commands and prerequisites match maintained project instructions.
- No secrets/customer data are exposed; links resolve and test claims have evidence.

Report actionable findings only, with severity, file/line, evidence, and a concise correction. Do not edit files.


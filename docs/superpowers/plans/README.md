# Plans Index

One line per plan: date, topic, status (done | active | superseded | unknown).

- 2026-07-23 - Stage roadmap (Stage 1 -> 1.1 -> 2) - superseded (by the 2026-10-24 improvement plan and the 2026-10-27 roadmap)
- 2026-07-23 - Stage 1 implementation (MCP server, REST API, RLS, resolver) - done (Stage 1 complete per CLAUDE.md)
- 2026-07-24 - Stage 1.1 security audit report - done (audit status PASS)
- 2026-07-24 - Stage 1.1 production hardening - done (RLS role, IDOR, RBAC, validation; see security audit)
- 2026-07-25 - Stage 2 Angular portal, OAuth2, dynamic skills - done/partly superseded by 2026-10-24 improvement plan (status: unknown for remaining items)
- 2026-07-27 - Stage-A bugfixes (file only on master, untracked) - superseded/unknown - archive by user from master checkout. Verified from code: Task 4 (invalid type/scope error handling in ItemController) is implemented; Task 1 (TEXT_EVENT_STREAM) literal is absent from McpIntegrationTest, which uses `Accept: application/json, text/event-stream` header strings instead.
- 2026-07-27 - UX redesign (remove enforcement, scope-aware RBAC, Items -> MCP) - done (enforcement removed in V9 per CLAUDE.md)
- 2026-10-24 - Improvement plan (rounds 1-7: hardening, features) - done (header states rounds 1-7 implemented and verified)
- 2026-10-27 - Next-steps roadmap (phases 0-3) - active

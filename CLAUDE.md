### 2026-10-24 Hardening & Feature Suite (COMPLETE ✅)

**Technical & Performance Hardening:**
- ✅ **Database-pushed item list filtering**: Replaced in-memory filtering in `TprItemRepository` with parameterized SQL query matching `tenantId`, `type`, `scopeType`, and `scopeId`.
- ✅ **N+1 Resolver query eliminated**: `TprResolver` bulk-fetches published versions across all candidate items using `findByItemIdInAndChannelAndLifecycle`.
- ✅ **Production security validator**: `ProductionSecurityValidator` prevents boot in production (`prod`, `production`, `kubernetes`) if demo mode, mock OAuth2, or default JWT secrets are active.
- ✅ **RBAC gate on version creation**: `VersionController` now rejects version creation on items the user does not have permission to edit (`403 Forbidden`).
- ✅ **Input validation**: `ItemService.update` validates display name and description lengths.

**Frontend Features & Admin Experience:**
- ✅ **Personal Access Token (PAT) Self-Service UI (`/admin/tokens`)**: Generate tokens with configurable expiration, 1-click clipboard copy of initial secret, view last-used time, and revoke active tokens.
- ✅ **Projects & MCP Configuration (`/admin/projects`)**: Team workspace overview with user role badges, item navigation, and 1-click generation/copying of `mcpServers` JSON snippets for Claude Desktop & Cursor.
- ✅ **Instant Hybrid Search**: Sticky navbar search connected to `/api/v1/search` with dynamic results dropdown and keyboard navigation.
- ✅ **Windows Nx stability**: `NX_SOCKET_DIR=C:/temp/nx` configured in `frontend/.env` to eliminate Windows IPC pipe name length overflow.

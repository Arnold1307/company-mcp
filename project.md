# TPR-Platform

**Centralized MCP server for Tools, Prompts, and Resources (TPR) management across tenant / project / user scopes.**

- **Backend** — Spring Boot 3.4.1 · Spring AI 2.0.0 MCP · PostgreSQL 16 · Flyway · PAT + OAuth2 auth
- **Frontend** — Angular 18 · Nx monorepo · Docker (nginx reverse-proxy)
- **Status** — Stage 2 active (`feat/tpr-platform-stage-2`)

---

## Quick Links

| Resource | Local (Docker) | Local (Dev) |
|---|---|---|
| **Admin Portal** | http://localhost:4200 | http://localhost:4200 |
| **Swagger UI** | http://localhost:4200/swagger-ui.html | http://localhost:8080/swagger-ui.html |
| **OpenAPI JSON** | http://localhost:4200/api-docs | http://localhost:8080/api-docs |
| **Health** | http://localhost:8080/actuator/health | http://localhost:8080/actuator/health |
| **MCP (demo-shop)** | http://localhost:8080/mcp/t/papplic/p/demo-shop | — |

---

## Stack

### Quick Start (Docker — recommended)

```bash
docker compose up -d --build
```

- PostgreSQL on `:5432` (db/user/pass: `tpr`/`tpr`/`tpr`)
- Backend (Spring Boot) on `:8080`
- Frontend (Angular + nginx) on `:4200`
- Flyway migrations run automatically on startup

**Demo login:** http://localhost:4200 — click Alice (Admin), Bob (Editor), or Carol (Viewer) for instant access.

### Local Development

```bash
# 1. Start only PostgreSQL
docker compose up -d postgres

# 2. Backend
cd backend && ./mvnw spring-boot:run

# 3. Frontend
cd frontend && npm ci && npm start
```

---

## Architecture

```
Browser  ──► nginx (:4200)  ──► Angular SPA
                │
                ├──/api/**  ──► Spring Boot (:8080)  ──► PostgreSQL (:5432)
                ├──/mcp/**  ──►     │
                ├──/oauth2/**──►    │
                └──/swagger-ui/**─► │
                                    │
                               Spring AI MCP Server
                               (stdio + HTTP transports)
```

### Layers

| Layer | Package | Responsibility |
|---|---|---|
| `config/` | `de.papplic.ccr.config` | Security (PAT + OAuth2), virtual threads, MCP transport |
| `iam/` | `de.papplic.ccr.iam` | Tenants, projects, users, roles, PAT tokens |
| `catalog/` | `de.papplic.ccr.catalog` | Items, versions (lifecycle), subscriptions |
| `resolution/` | `de.papplic.ccr.resolution` | Effective item set per user+project (cached 5 min) |
| `mcp/` | `de.papplic.ccr.mcp` | `skill_search`, `load_skill`, MCP Prompts, MCP Resources |
| `portal/` | `de.papplic.ccr.portal` | REST API controllers |
| `analytics/` | `de.papplic.ccr.analytics` | Usage aggregation, trending, dashboard stats |
| `search/` | `de.papplic.ccr.search` | pgvector embeddings + FTS hybrid search |
| `telemetry/` | `de.papplic.ccr.telemetry` | Async usage event recording |
| `oauth2/` | `de.papplic.ccr.oauth2` | Entra ID OIDC user provisioning + role sync |

---

## REST API Reference

> **Full interactive docs:** [Swagger UI →](http://localhost:4200/swagger-ui.html)  
> **OpenAPI JSON:** [/api-docs →](http://localhost:4200/api-docs)

All endpoints require `Authorization: Bearer <token>` (PAT or OAuth2 session).  
Base path: `http://localhost:4200/api/v1` (via nginx) or `http://localhost:8080/api/v1` (direct).

### Items

| Method | Path | Description |
|---|---|---|
| `GET` | [`/api/v1/items`](http://localhost:4200/api/v1/items) | List all items (filter: `?type=TOOL\|PROMPT\|RESOURCE`) |
| `GET` | `/api/v1/items/{itemId}` | Get single item |
| `POST` | `/api/v1/items` | Create item |
| `PUT` | `/api/v1/items/{itemId}` | Update item |
| `DELETE` | `/api/v1/items/{itemId}` | Delete item |

### Versions

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v1/items/{itemId}/versions` | List versions |
| `GET` | `/api/v1/items/{itemId}/versions/{versionId}` | Get version |
| `POST` | `/api/v1/items/{itemId}/versions` | Create version (DRAFT) |
| `PUT` | `/api/v1/items/{itemId}/versions/{versionId}/publish` | DRAFT → PUBLISHED |
| `PUT` | `/api/v1/items/{itemId}/versions/{versionId}/deprecate` | PUBLISHED → DEPRECATED |
| `PUT` | `/api/v1/items/{itemId}/versions/{versionId}/archive` | DEPRECATED → ARCHIVED |

### Subscriptions

| Method | Path | Description |
|---|---|---|
| `GET` | [`/api/v1/subscriptions`](http://localhost:4200/api/v1/subscriptions) | List user's subscriptions |
| `PUT` | `/api/v1/items/{itemId}/subscription` | Opt in/out (`{optedIn: true\|false}`) |
| `DELETE` | `/api/v1/items/{itemId}/subscription` | Remove subscription |

### Resolve

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v1/resolve?projectSlug={slug}` | Effective item set for current user + project |

### Search

| Method | Path | Description |
|---|---|---|
| `GET` | [`/api/v1/search?q={query}&projectSlug={slug}`](http://localhost:4200/api/v1/search?q=test) | Hybrid vector + FTS search |

### Analytics

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v1/analytics/stats` | Total tenant stats |
| `GET` | `/api/v1/analytics/top-items?limit=10&from=2026-01-01&to=2026-12-31` | Top used items |
| `GET` | `/api/v1/analytics/daily-activity?from=2026-07-01&to=2026-07-31` | Events per day |
| `GET` | `/api/v1/analytics/user-activity?limit=10` | Current user's top items |

### Tokens (PAT)

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v1/tokens` | List current user's PATs |
| `POST` | `/api/v1/tokens` | Create PAT (returns full token once) |
| `DELETE` | `/api/v1/tokens/{tokenId}` | Revoke PAT |

### Tenants & Projects

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v1/tenants/{slug}` | Get tenant metadata |
| `GET` | `/api/v1/tenants/{slug}/projects` | List projects |
| `GET` | `/api/v1/tenants/{slug}/projects/{projectSlug}` | Get project |

---

## MCP Server

```json
{
  "mcpServers": {
    "tpr": {
      "type": "http",
      "url": "http://localhost:4200/mcp/t/papplic/p/demo-shop",
      "headers": {
        "Authorization": "Bearer ccr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
      }
    }
  }
}
```

**MCP Routes:**
- `/mcp/t/{tenantSlug}/p/{projectSlug}` — project-scoped resolution
- `/mcp/t/{tenantSlug}` — tenant-only resolution

**Native MCP primitives exposed:**
- `prompts/list` + `prompts/get` — catalog `PROMPT` items
- `resources/list` + `resources/read` — catalog `RESOURCE` items
- `tools/call skill_search` — search effective skill set
- `tools/call load_skill` — load skill content by name

---

## Database

### Seed Test Accounts

| User | Role | PAT Token |
|---|---|---|
| Alice | ADMIN (tenant) | `ccr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa` |
| Bob | EDITOR (demo-shop) | `ccr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb` |
| Carol | VIEWER | `ccr_cccccccccccccccccccccccccccccccccccccccc` |

### Flyway Migrations

| Version | File | Purpose |
|---|---|---|
| V1 | `V1__schema.sql` | 9 tables + RLS policies |
| V2 | `V2__seed_testdata.sql` | Seed matrix (tenant, users, items) |
| V3 | `V3__fix_rls_empty_tenant_context.sql` | NULLIF wrapper for RLS reset bug |
| V4 | `V4__pat_owner_bypass_for_app_role.sql` | PAT table ownership → tpr_app |
| V5 | `V5__provision_app_role.sql` | Non-superuser tpr_app role |
| V6 | `V6__add_app_role_oauth2_id.sql` | app_role + oauth2_id for OIDC |
| V7 | `V7__add_pgvector_search.sql` | pgvector extension + embedding + FTS |

### Row-Level Security

RLS is `ENABLED + FORCE` on all tenant-scoped tables. Policy:

```sql
USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)
```

Activation: `TenantContext.activate(tenantId)` — sets `app.current_tenant_id` for the current transaction.  
The app connects as non-superuser `tpr_app` — RLS is always enforced. Startup will fail if superuser is detected.

---

## Frontend Structure

```
frontend/
├── apps/admin/         Admin portal (Angular 18, standalone components)
│   └── src/app/
│       ├── pages/      login, dashboard
│       ├── items/      item browser, detail, CRUD forms
│       ├── subscriptions/ subscription list
│       └── layouts/    dashboard layout (navbar + sidebar)
└── libs/shared/
    ├── auth/           AuthService, AuthGuard, AuthInterceptor
    ├── api/            ItemService, VersionService, SubscriptionService
    ├── types/          TprItem, TprItemVersion, Subscription models
    └── ui/             Shared UI components
```

**Key frontend routes:**

| Path | Component | Auth |
|---|---|---|
| `/login` | LoginComponent | Public |
| `/admin` | DashboardLayout | AuthGuard |
| `/admin/items` | Item browser | AuthGuard |
| `/admin/items/:id` | Item detail + versions + subscription | AuthGuard |
| `/admin/items/new` | Create item form | AuthGuard |
| `/admin/subscriptions` | Subscriptions list | AuthGuard |

---

## Scope Precedence & Enforcement

**Precedence:** `USER > PROJECT > TENANT` (except PFLICHT always wins)

**Enforcement levels:**

| Level | Behaviour |
|---|---|
| `PFLICHT` | Mandatory — always in effective set, no opt-out |
| `STANDARD` | Default on — in effective set unless user opts out |
| `OPTIONAL` | Default off — only in effective set if user opts in |

---

## References

- [Swagger UI](http://localhost:4200/swagger-ui.html) — interactive API explorer
- [OpenAPI JSON](http://localhost:4200/api-docs) — machine-readable spec
- [Design Spec](docs/superpowers/specs/2026-07-23-tpr-platform-stage1-design.md)
- [Stage 2 Plan](docs/superpowers/plans/2026-07-25-tpr-platform-stage-2.md)
- [Spring AI MCP](https://docs.spring.io/spring-ai/reference/api/mcp/mcp-server-boot-starter-docs.html)
- [PostgreSQL RLS](https://www.postgresql.org/docs/current/ddl-rowsecurity.html)

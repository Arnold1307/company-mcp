# TPR-Plattform — Stage 1 Design Spec

**Date:** 2026-07-23
**Status:** Approved
**Scope:** Stage 1 — MCP-Server with PAT auth, PostgreSQL schema, Resolver, REST API

---

## 1. Overview

The TPR-Plattform is a centralized MCP server for managing Tools, Prompts, and Resources across three scopes (Tenant, Project, User). Stage 1 delivers the MCP server with PAT authentication, the resolver engine, a REST management API, and seed test data — no frontend.

### Decisions

| Decision | Choice |
|---|---|
| Maven groupId / base package | `de.papplic.ccr` |
| Artifact ID | `tpr-platform` |
| MCP tools exposed | Meta-tools only (`skill_search`, `load_skill`) |
| Row Level Security | Active from Stage 1 |
| Catalog management | REST API + seed data |
| Skill delivery | MCP prompt + resource |
| Item types | All three (TOOL, PROMPT, RESOURCE) |
| Reactive/blocking bridge | WebFlux MCP + JPA on Java 21 virtual threads |
| Project structure | Single Maven module, package-level separation |

---

## 2. Project Structure & Build

```
tpr-platform/
├── src/main/java/de/papplic/ccr/
│   ├── TprPlatformApplication.java
│   ├── catalog/          # Item, Version, Publishing, repositories
│   ├── resolution/       # Resolver, EffectiveSet, cache
│   ├── iam/              # User, Project, Tenant, RoleBinding, PAT, auth filter
│   ├── mcp/              # @Tool methods (skill_search, load_skill), session context
│   ├── portal/           # REST controllers for CRUD management
│   └── telemetry/        # Usage recording
├── src/main/resources/
│   ├── application.yml
│   └── db/migration/
│       ├── V1__schema.sql
│       └── V2__seed_testdata.sql
├── src/test/java/de/papplic/ccr/
│   ├── resolution/       # Resolver tests against seed matrix
│   ├── mcp/              # MCP integration tests
│   └── iam/              # Auth tests
├── docker-compose.yml    # PostgreSQL 16
└── pom.xml
```

### Dependencies

- `spring-ai-starter-mcp-server-webflux` — MCP over Streamable HTTP
- `spring-boot-starter-data-jpa` — persistence
- `spring-boot-starter-security` — PAT auth
- `spring-boot-starter-validation` — input validation
- `org.postgresql:postgresql` — driver
- `org.flywaydb:flyway-core` + `flyway-database-postgresql` — migrations
- `org.testcontainers:postgresql` — test DB
- Java 21, `spring.threads.virtual.enabled=true`

### Package dependencies (one-directional)

`mcp` → `resolution` → `catalog` + `iam`. `portal` → `catalog` + `iam`. No cycles.

---

## 3. Database Schema

Eight tables, all with `tenant_id` for RLS. UUIDs as primary keys.

### Core identity

```
tenant (id, slug, name, created_at)
  └── slug is unique, e.g. "papplic"

project (id, tenant_id FK, slug, name, created_at)
  └── unique(tenant_id, slug)

app_user (id, tenant_id FK, username, email, password_hash, created_at)
  └── unique(tenant_id, username)
  └── password_hash: bcrypt, for portal login
```

### Authorization

```
role_binding (id, tenant_id FK, user_id FK, scope_type, scope_id, role, created_at)
  └── scope_type: TENANT | PROJECT
  └── scope_id: polymorphic → tenant.id or project.id (no FK, service validates)
  └── role: ADMIN | EDITOR | VIEWER
  └── unique(user_id, scope_type, scope_id)

personal_access_token (id, tenant_id FK, user_id FK, name, token_hash, token_prefix, expires_at, last_used_at, created_at)
  └── token_hash: SHA-256 of the full token
  └── token_prefix: first 8 chars, for identification ("ccr_a1b2c3d4...")
```

### Catalog

```
tpr_item (id, tenant_id FK, name, display_name, description, type, scope_type, scope_id, enforcement, created_by FK, created_at, updated_at)
  └── type: TOOL | PROMPT | RESOURCE
  └── scope_type: TENANT | PROJECT | USER
  └── scope_id: polymorphic → tenant.id, project.id, or app_user.id
  └── enforcement: PFLICHT | STANDARD | OPTIONAL
  └── unique(tenant_id, name, scope_type, scope_id)

tpr_item_version (id, tenant_id FK, item_id FK, version_number, channel, lifecycle, content_type, content, created_at)
  └── channel: STABLE | BETA
  └── lifecycle: DRAFT | PUBLISHED | DEPRECATED | ARCHIVED
  └── content_type: TOOL_DEFINITION | PROMPT_TEMPLATE | RESOURCE_TEXT | SKILL_MARKDOWN
  └── content: TEXT
  └── unique(item_id, version_number)

subscription (id, tenant_id FK, user_id FK, item_id FK, opted_in, pinned_version FK nullable, created_at, updated_at)
  └── pinned_version: FK → tpr_item_version.id (unused in Stage 1)
  └── unique(user_id, item_id)
```

### Telemetry

```
tpr_usage (id, tenant_id FK, user_id FK, item_id FK, version_id FK, project_id FK nullable, action, created_at)
  └── action: SEARCH | LOAD | EXECUTE
```

### Row Level Security

Applied to every table with `tenant_id`:

```sql
ALTER TABLE <table> ENABLE ROW LEVEL SECURITY;
CREATE POLICY tenant_isolation ON <table>
  USING (tenant_id = current_setting('app.current_tenant_id')::uuid);
```

The application sets `app.current_tenant_id` via `SET LOCAL` at the start of each transaction, derived from the authenticated user's tenant. `SET LOCAL` scopes to the transaction so pooled connections stay clean.

---

## 4. IAM & Authentication

### PAT format

- Format: `ccr_` prefix + 40 random hex chars → 44 chars total
- On creation: return full token once, store SHA-256 hash + 8-char prefix
- Optional expiry via `expires_at`
- `last_used_at` updated on each successful auth

### Authentication flow

```
Request with "Authorization: Bearer ccr_..." header
  → WebFilter (TokenAuthenticationFilter)
    → SHA-256 hash the token
    → Look up personal_access_token by token_hash
    → Check expiry
    → Load app_user + role_bindings
    → Build TprPrincipal (userId, tenantId, username)
    → Set app.current_tenant_id on JDBC connection (for RLS)
    → Update last_used_at
```

### Authorization rules

| Action | Required |
|---|---|
| MCP tools/list, skill_search, load_skill | Any authenticated user |
| Read items (any scope) | Any authenticated user within tenant |
| Write TENANT items | ADMIN on TENANT scope |
| Write PROJECT items | EDITOR or ADMIN on that PROJECT |
| Write USER items | Only the owning user |
| Manage subscriptions | Only the owning user |
| Create/revoke PATs | Only the owning user |

---

## 5. Catalog — Items & Versions

### Version lifecycle

```
DRAFT → PUBLISHED → DEPRECATED → ARCHIVED
```

- Only one PUBLISHED version per channel per item at a time
- Publishing a new version auto-deprecates the previous one in the same channel
- DRAFT: visible only to owner/editor for preview
- DEPRECATED: won't be picked by new resolutions
- ARCHIVED: invisible

### Version selection

Latest PUBLISHED version in STABLE channel. A `pinned_version` column on `subscription` (nullable UUID FK → `tpr_item_version`) exists in the schema for future use but is ignored by the Stage 1 resolver.

### Collision handling

- `unique(tenant_id, name, scope_type, scope_id)` prevents same-scope collisions at write time
- Cross-scope same-name items are allowed — the Resolver handles precedence at read time
- REST API warns when creating an item that would be shadowed by a PFLICHT item at a higher scope

### Content types

| content_type | Used for | Format |
|---|---|---|
| TOOL_DEFINITION | TOOL items | JSON: name, description, inputSchema |
| PROMPT_TEMPLATE | PROMPT items | Markdown with `{{parameter}}` placeholders |
| RESOURCE_TEXT | RESOURCE items | Plain text or markdown |
| SKILL_MARKDOWN | Compound skills | Markdown with frontmatter |

---

## 6. Resolver

Protocol-free, no MCP knowledge. Pure domain logic.

### Input / Output

- **Input:** `(userId, projectId nullable)`
- **Output:** `List<ResolvedItem>` — item metadata + selected version content

### Algorithm

1. **Collect candidates:**
   - All TENANT-scoped items for the user's tenant
   - All PROJECT-scoped items for the project (if projectId != null)
   - All USER-scoped items for the user

2. **Group by item name**

3. **Apply precedence + enforcement per name:**
   - If any candidate has enforcement=PFLICHT → that one wins (if multiple PFLICHT: TENANT wins)
   - Otherwise: USER > PROJECT > TENANT

4. **Apply subscriptions:**
   - PFLICHT → always included, subscription ignored
   - STANDARD → included unless user has `opted_in=false`
   - OPTIONAL → excluded unless user has `opted_in=true`

5. **Select version:** latest PUBLISHED in STABLE channel

6. **Return `List<ResolvedItem>`**

### ResolvedItem

```java
ResolvedItem {
    UUID itemId;
    String name;
    String displayName;
    ItemType type;
    ScopeType scopeType;
    Enforcement enforcement;
    String content;
    String contentType;
    String versionNumber;
}
```

### Caching

- In-memory `ConcurrentHashMap` per `(userId, projectId)` with 5-minute TTL
- Invalidated on item/subscription/version changes
- Single-instance deployment in Stage 1

---

## 7. MCP Adapter

### URL routing

```
/mcp/t/{tenantSlug}/p/{projectSlug}  → tenant + project context
/mcp/t/{tenantSlug}                  → tenant only, projectId=null
```

Slugs resolved to UUIDs on session init. Combined with the authenticated user, this gives the Resolver its `(userId, projectId)` input.

### MCP primitive mapping

| TPR type | MCP primitive | Behavior |
|---|---|---|
| TOOL | tool (meta-tools only) | NOT registered 1:1. Returned by `skill_search`, loaded via `load_skill`. |
| PROMPT | prompt | Each PROMPT item → MCP prompt in `prompts/list` (visible as slash commands) |
| RESOURCE | resource | Each RESOURCE item → MCP resource in `resources/list` |

### Meta-tools

```
skill_search(query: string, type?: TOOL|PROMPT|RESOURCE) → List<SkillSummary>
  - Searches effective set by name/displayName/description
  - Stage 1: case-insensitive substring match
  - Returns: name, displayName, description, type, enforcement (no content)

load_skill(name: string) → SkillContent
  - Loads item from effective set by name
  - Returns full content of selected version
  - Records LOAD event in tpr_usage
```

### Registration on list calls

On `tools/list`: returns `skill_search` + `load_skill`.
On `prompts/list`: returns all PROMPT-type resolved items.
On `resources/list`: returns all RESOURCE-type resolved items.

### Telemetry

`skill_search` → SEARCH event. `load_skill` → LOAD event. Both written asynchronously (fire-and-forget on virtual thread).

---

## 8. REST API

All endpoints under `/api/v1`, authenticated via PAT.

### Tenant & Project (read-only in Stage 1)

```
GET  /api/v1/tenants/{tenantSlug}
GET  /api/v1/tenants/{tenantSlug}/projects
GET  /api/v1/tenants/{tenantSlug}/projects/{projectSlug}
```

### Items CRUD

```
GET    /api/v1/items                                          # list, filter by type/scope/enforcement
GET    /api/v1/items/{itemId}
POST   /api/v1/items                                          # create + initial version
PUT    /api/v1/items/{itemId}                                  # update metadata
DELETE /api/v1/items/{itemId}                                  # hard delete; rejected if enforcement=PFLICHT or active subscriptions exist
```

### Versions

```
GET    /api/v1/items/{itemId}/versions
GET    /api/v1/items/{itemId}/versions/{versionId}
POST   /api/v1/items/{itemId}/versions                        # create (DRAFT)
PUT    /api/v1/items/{itemId}/versions/{versionId}/publish     # DRAFT → PUBLISHED
PUT    /api/v1/items/{itemId}/versions/{versionId}/deprecate   # PUBLISHED → DEPRECATED
PUT    /api/v1/items/{itemId}/versions/{versionId}/archive     # DEPRECATED → ARCHIVED
```

### Subscriptions

```
GET    /api/v1/subscriptions                                  # current user's subscriptions
PUT    /api/v1/items/{itemId}/subscription                     # opt-in/opt-out
DELETE /api/v1/items/{itemId}/subscription                     # remove (back to default)
```

### Effective set preview

```
GET    /api/v1/resolve?projectSlug={slug}
```

### PAT management

```
GET    /api/v1/tokens                                         # list (prefix + name + expiry)
POST   /api/v1/tokens                                         # create → returns full token once
DELETE /api/v1/tokens/{tokenId}                                # revoke
```

### Error format

```json
{
  "error": "ITEM_NAME_CONFLICT",
  "message": "An item named 'code-review' already exists at scope TENANT",
  "details": { "existingItemId": "..." }
}
```

---

## 9. Testing Strategy

### Test pyramid

| Layer | Tool | Covers |
|---|---|---|
| Unit | JUnit 5 | Resolver logic, precedence, enforcement, version selection |
| Integration | Testcontainers (PostgreSQL) | Repositories, RLS policies, Flyway migrations |
| MCP integration | Spring AI MCP test client | End-to-end: auth → resolve → tools/list, skill_search, load_skill |
| API | WebTestClient | REST endpoints, authorization, error responses |

### Seed data (V2__seed_testdata.sql)

**Users and roles:**

| User | Roles |
|---|---|
| `alice` | ADMIN on TENANT |
| `bob` | EDITOR on "demo-shop", VIEWER on "backend-api" |
| `carol` | No project roles |

Each user gets a pre-hashed PAT.

**Item matrix:**

| Item name | Scope | Enforcement | Purpose |
|---|---|---|---|
| `company-style-guide` | TENANT | PFLICHT | Mandatory, can't be overridden |
| `security-scanner` | TENANT | STANDARD | Default on, can opt out |
| `experimental-linter` | TENANT | OPTIONAL | Default off, can opt in |
| `code-formatter` | TENANT | STANDARD | Precedence test (same name at PROJECT) |
| `shop-deploy` | PROJECT (demo-shop) | STANDARD | Project-specific item |
| `code-formatter` | PROJECT (demo-shop) | STANDARD | Precedence test (PROJECT > TENANT) |
| `carol-snippet` | USER (carol) | STANDARD | Private user item |
| `company-style-guide` | USER (bob) | STANDARD | PFLICHT override test (PFLICHT wins) |
| `experimental-linter` | PROJECT (demo-shop) | OPTIONAL | Cross-scope same name, subscription test |

**Subscriptions:**

| User | Item | opted_in |
|---|---|---|
| `bob` | `security-scanner` | false |
| `carol` | `experimental-linter` | true |

### Resolver test expectations

```
alice + demo-shop:
  ✓ company-style-guide (PFLICHT, TENANT)
  ✓ security-scanner (STANDARD, no opt-out)
  ✓ code-formatter (PROJECT version wins over TENANT by precedence)
  ✓ shop-deploy (PROJECT STANDARD)
  ✗ experimental-linter (OPTIONAL, no opt-in)

bob + demo-shop:
  ✓ company-style-guide (PFLICHT wins over bob's USER override)
  ✗ security-scanner (bob opted out)
  ✓ code-formatter (PROJECT version, precedence)
  ✓ shop-deploy (PROJECT STANDARD)
  ✗ experimental-linter (OPTIONAL, no opt-in from bob)

carol + no project:
  ✓ company-style-guide (PFLICHT)
  ✓ security-scanner (STANDARD, no opt-out)
  ✓ code-formatter (TENANT version, no project context)
  ✓ experimental-linter (OPTIONAL, carol opted in)
  ✓ carol-snippet (USER item)
  ✗ shop-deploy (no project context)

carol + demo-shop:
  ✓ company-style-guide (PFLICHT)
  ✓ security-scanner (STANDARD, no opt-out)
  ✓ code-formatter (PROJECT version wins over TENANT)
  ✓ experimental-linter (OPTIONAL, carol opted in)
  ✓ carol-snippet (USER item)
  ✓ shop-deploy (PROJECT STANDARD)
```

### RLS tests

- Queries with `app.current_tenant_id` set → only that tenant's data
- Queries without session variable → RLS blocks
- Cross-tenant access impossible

---

## 10. Docker Compose & Configuration

### docker-compose.yml

PostgreSQL 16 on port 5432. DB/user/password: `tpr`.

### application.yml

- `spring.threads.virtual.enabled: true`
- `spring.jpa.hibernate.ddl-auto: validate` (Flyway owns schema)
- `spring.jpa.open-in-view: false`
- `server.port: 8080`

### MCP client config (.mcp.json)

```json
{
  "mcpServers": {
    "tpr": {
      "type": "http",
      "url": "http://localhost:8080/mcp/t/papplic/p/demo-shop",
      "headers": { "Authorization": "Bearer ${TPR_TOKEN}" }
    }
  }
}
```

### Profiles

- `default` — local dev against Docker PostgreSQL
- `test` — Testcontainers, overrides in `application-test.yml`

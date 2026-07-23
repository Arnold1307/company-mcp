# MCP Server Configuration — TPR-Plattform

This document covers how to configure and test the TPR-Plattform as an MCP server in Claude Code and other MCP clients.

## Server Details

| Property | Value |
|----------|-------|
| **Name** | tpr-platform |
| **Type** | HTTP (Streamable) |
| **Host** | localhost:8080 (dev) or production URL |
| **Protocol** | Streamable HTTP (WebFlux) |
| **Spring AI Version** | 2.0.0 |
| **Server Type** | SYNC (not ASYNC) |

## Starting the MCP Server

### Local Development

**1. Start PostgreSQL (docker-compose)**
```bash
docker-compose up -d
```

**2. Start the Spring Boot app**
```bash
./mvnw spring-boot:run
```

Server will be available at `http://localhost:8080` after ~10 seconds.

**3. Verify server is responding**
```bash
curl -s http://localhost:8080/api/v1/items \
  -H "Authorization: Bearer ccr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa" | jq .
```

## URL Routes

### MCP Endpoints

All MCP requests go through `/mcp` with optional tenant and project context:

| Route | Purpose |
|-------|---------|
| `/mcp/t/{tenantSlug}/p/{projectSlug}` | Project-scoped resolution (full context) |
| `/mcp/t/{tenantSlug}` | Tenant-only resolution (no project context) |
| `/mcp` | Generic MCP endpoint (no context) |

The server supports the MCP protocol on all three routes:
- `tools/list` → Returns `skill_search` and `load_skill` meta-tools
- `prompts/list` → Returns PROMPT-type items from resolved set
- `resources/list` → Returns RESOURCE-type items from resolved set
- `tool_call` → Calls `skill_search` or `load_skill` with parameters

### REST API Endpoints

Base path: `/api/v1` (all require `Authorization: Bearer ccr_...`)

| Endpoint | Purpose |
|----------|---------|
| `GET /items` | List items (filter by ?type=TOOL\|PROMPT\|RESOURCE) |
| `GET /items/{id}` | Get single item |
| `POST /items` | Create item |
| `PUT /items/{id}` | Update item |
| `DELETE /items/{id}` | Delete item |
| `GET /items/{id}/versions` | List versions |
| `POST /items/{id}/versions` | Create version |
| `PUT /items/{id}/versions/{id}/publish` | Publish version |
| `PUT /items/{id}/versions/{id}/deprecate` | Deprecate version |
| `PUT /items/{id}/versions/{id}/archive` | Archive version |
| `GET /subscriptions` | List user's subscriptions |
| `PUT /items/{id}/subscription` | Set subscription (opt-in/out) |
| `DELETE /items/{id}/subscription` | Remove subscription |
| `GET /tokens` | List PATs |
| `POST /tokens` | Create PAT |
| `DELETE /tokens/{id}` | Revoke PAT |
| `GET /resolve?projectSlug={slug}` | Resolve effective set |
| `GET /tenants/{slug}` | Get tenant metadata |
| `GET /tenants/{slug}/projects` | List projects |

## Claude Code `.mcp.json` Configuration

Add the following to your `.mcp.json` to use the TPR-Platform as an MCP server:

### Development (localhost)

```json
{
  "mcpServers": {
    "tpr": {
      "type": "http",
      "url": "http://localhost:8080/mcp/t/papplic/p/demo-shop",
      "headers": {
        "Authorization": "Bearer ccr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
      },
      "description": "TPR-Plattform dev (alice, demo-shop project context)"
    }
  }
}
```

### Production Deployment

```json
{
  "mcpServers": {
    "tpr": {
      "type": "http",
      "url": "https://tpr.example.com/mcp/t/papplic/p/demo-shop",
      "headers": {
        "Authorization": "Bearer ccr_<your-pat-token>"
      },
      "description": "TPR-Plattform production (alice, demo-shop project context)"
    }
  }
}
```

Replace:
- `tpr.example.com` with your production domain
- `ccr_<your-pat-token>` with a valid PAT (see Seed Tokens section below)

## Seed Test Tokens

**For development/testing only.** These tokens exist in the seed database and have full permissions:

| User | Token | Tenant | Permissions |
|------|-------|--------|-------------|
| alice | `ccr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa` | papplic | ADMIN on TENANT |
| bob | `ccr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb` | papplic | EDITOR on demo-shop, VIEWER on backend-api |
| carol | `ccr_cccccccccccccccccccccccccccccccccccccccc` | papplic | No project roles (tenant-only) |

## Using the MCP Server in Claude

Once configured in `.mcp.json`, the TPR-Platform MCP server provides these capabilities:

### Tools

**`skill_search`**
- Search effective set by query (name, displayName, description)
- Filter by type (TOOL, PROMPT, RESOURCE)
- Returns summary without content

Example:
```
/skill_search style-guide PROMPT
```

**`load_skill`**
- Load full content of a skill from effective set
- Returns name, displayName, type, contentType, content, versionNumber

Example:
```
/load_skill company-style-guide
```

### Prompts

Each PROMPT-type item in the effective set becomes a slash command:

```
/company-style-guide
```

Prompts are resolved per user + project context, so alice in demo-shop sees only items applicable to that context.

### Resources

Each RESOURCE-type item in the effective set is available as a resource:

```
[resource:code-formatter]
```

Resources include formatting rules, templates, and other reference material.

## Authentication

### PAT Token Format

- **Format:** `ccr_` prefix + 40 random hex characters (44 chars total)
- **Storage:** SHA-256 hash stored in DB; raw token returned only at creation time
- **Expiry:** Optional (default: never expires)
- **Scope:** Tenant-scoped (user authenticated within their tenant)

### Creating a PAT (REST API)

```bash
curl -X POST http://localhost:8080/api/v1/tokens \
  -H "Authorization: Bearer ccr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa" \
  -H "Content-Type: application/json" \
  -d '{
    "name": "my-dev-token",
    "expiresAt": "2026-12-31T23:59:59Z"
  }'
```

Response (token returned once):
```json
{
  "id": "e5e5e5e5-0000-4000-8000-000000000001",
  "name": "my-dev-token",
  "token": "ccr_<40-hex-chars>",
  "prefix": "ccr_abcd"
}
```

**Important:** Save the full token immediately; it won't be shown again.

### Revoking a PAT

```bash
curl -X DELETE http://localhost:8080/api/v1/tokens/e5e5e5e5-0000-4000-8000-000000000001 \
  -H "Authorization: Bearer ccr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
```

## Effective Set Resolution

The MCP server computes an "effective set" of items based on:

1. **Scope precedence:** USER > PROJECT > TENANT (highest precedence wins, except PFLICHT)
2. **Enforcement:** PFLICHT (always on) > STANDARD (default on, opt-out) > OPTIONAL (default off, opt-in)
3. **Subscriptions:** User's opt-in/opt-out overrides enforcement (with exceptions)
4. **Project context:** If projectId provided, includes PROJECT-scoped items; otherwise only TENANT+USER

### Example: Effective Set for alice + demo-shop

| Item | Scope | Enforcement | Subscription | Included | Notes |
|------|-------|-------------|--------------|----------|-------|
| company-style-guide | TENANT | PFLICHT | — | ✅ | PFLICHT always wins |
| security-scanner | TENANT | STANDARD | — | ✅ | STANDARD default on |
| code-formatter | PROJECT | STANDARD | — | ✅ | PROJECT > TENANT precedence |
| shop-deploy | PROJECT | STANDARD | — | ✅ | Project-scoped, alice can access |
| experimental-linter | TENANT | OPTIONAL | (not opted in) | ❌ | OPTIONAL requires opt-in |
| carol-snippet | USER (carol) | STANDARD | — | ❌ | USER item, not alice's |

See `TprResolverIntegrationTest` for 4 comprehensive scenarios.

## Context Routing

The MCP server routes requests based on URL path:

```
/mcp/t/{tenantSlug}/p/{projectSlug}
  ↓
McpContextFilter extracts slugs to headers
  X-TPR-Tenant-Slug: papplic
  X-TPR-Project-Slug: demo-shop
  ↓
McpConfig.contextExtractor resolves to UUIDs
  tenantId: a1a1a1a1-0000-4000-8000-000000000001
  projectId: b2b2b2b2-0000-4000-8000-000000000001
  ↓
McpToolProvider.skill_search/load_skill calls resolver with full context
```

**Known Issue (Task 7 Review):** The tenant ID is derived from the URL header instead of the authenticated principal's tenant, allowing cross-tenant access. Manual fix needed before production deployment.

## Testing the MCP Server

### 1. Direct HTTP Requests

```bash
# skill_search
curl -s 'http://localhost:8080/mcp/t/papplic/p/demo-shop' \
  -H "Authorization: Bearer ccr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa" \
  -X POST \
  -H "Content-Type: application/json" \
  -d '{
    "jsonrpc": "2.0",
    "id": 1,
    "method": "tools/call",
    "params": {
      "name": "skill_search",
      "arguments": {
        "query": "style",
        "type": null
      }
    }
  }' | jq .
```

### 2. Via Claude MCP Client

Configure `.mcp.json` and use Claude to interact:

```
search for style guide tools
```

Claude will call `skill_search` via the MCP server and show you results.

### 3. Automated Tests

```bash
./mvnw test -Dtest=McpIntegrationTest
```

Tests call `McpToolProvider` directly and verify:
- `skillSearch()` returns correct items
- `loadSkill()` returns full content
- Auth validates tokens
- Scope resolution works correctly

## Deploying to Production

1. **Build JAR:**
   ```bash
   ./mvnw clean package -DskipTests
   ```

2. **Set environment variables:**
   ```bash
   export SPRING_DATASOURCE_URL=jdbc:postgresql://prod-db:5432/tpr
   export SPRING_DATASOURCE_USERNAME=tpr_app
   export SPRING_DATASOURCE_PASSWORD=<secure-password>
   export SPRING_FLYWAY_USER=tpr
   export SPRING_FLYWAY_PASSWORD=<secure-password>
   ```

3. **Run server:**
   ```bash
   java -jar target/tpr-platform-0.1.0-SNAPSHOT.jar
   ```

4. **Health check:**
   ```bash
   curl https://tpr.example.com/api/v1/items \
     -H "Authorization: Bearer <valid-pat>"
   ```

5. **Configure CDN/reverse proxy** (optional):
   - HTTPS termination
   - Rate limiting
   - CORS headers if needed

## Known Issues (Task 7 Review)

| Issue | Severity | Impact | Workaround | Status |
|-------|----------|--------|-----------|--------|
| Tenant-isolation bypass | CRITICAL | Cross-tenant data leak | Don't expose to untrusted clients | Needs fix |
| Project-slug RLS failure | IMPORTANT | Project resolution fails under real RLS | Works in dev (superuser), fails in prod | Needs fix |
| Missing transport tests | IMPORTANT | HTTP path not verified | Manual testing required | Needs fix |
| Telemetry not tested | IMPORTANT | Usage events may not persist | Monitor logs for errors | Needs fix |
| Error handling incomplete | IMPORTANT | Raw exceptions instead of 400/422 | Return 500 on missing context | Needs fix |

See `CLAUDE.md` for full details and recommended fixes.

---

**MCP Server Status:** Ready for testing (Stage 1 dev/test build complete; Task 7 critical fixes pending for production)  
**Last Updated:** 2026-07-23  
**Spring AI Version:** 2.0.0

# TPR-Platform

Contributor entry points: [README](README.md) ·
[INTRODUCTION](INTRODUCTION.md) ·
[architecture diagram](docs/overview.svg) ·
[local Docker UI screenshot](docs/screenshots/ui.png) (demo accounts; local development only).

**Centralized MCP server for Tools, Prompts, and Resources (TPR) management across tenant / project / user scopes.**

- **Backend** — Spring Boot 4.2.0 · Spring AI 2.1.0 MCP · PostgreSQL 16 · Flyway 12 · PAT + OAuth2 auth · Java 25
- **Frontend** — Angular 22.3 · Nx 24.1 · TypeScript 6 · Node 24 (Build) · Docker (nginx 1.28 reverse-proxy, CSP für die SPA)
- **Status** — Stage 2 active. Upgrade and hardening round: see `docs/superpowers/plans/2026-10-24-tpr-improvement-plan.md`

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

## Status

Stage 1 complete, Stage 2 in progress. Latest changes (pagination, diff viewer, bundle import/export, optimistic locking V11, rate limiting, MCP set preview, Version Lifecycle Studio) are listed in `CLAUDE.md` under "Recent Changes".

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
| `org/` | `de.papplic.ccr.org` | Teams, categories, scopes (`COMPANY`/`PROJECT`/`PERSONAL`) & notifications + SSE |
| `skillcatalog/` | `de.papplic.ccr.skillcatalog` | Governed skill catalog, faceted search, versions, diffs, ratings/likes/comments, installations |
| `personalskill/` | `de.papplic.ccr.personalskill` | Personal skill workbench, AI draft SSE chat, benchmark & team promotion |
| `discover/` | `de.papplic.ccr.discover` | Git repository discovery, remote `SKILL.md` inspection & import as a submission |
| `eval/` | `de.papplic.ccr.eval` | Multi-model / multi-variant skill benchmark runner & run history |
| `ruleproposal/` | `de.papplic.ccr.ruleproposal` | Rule proposal intake & accept/dismiss review workflow |
| `governance/` | `de.papplic.ccr.governance` | Submission pipeline, eval/quality gates, GitLab MR sync & `tpr_item`/MCP sync |
| `ai/` | `de.papplic.ccr.ai` | Dynamic AI routing, data-boundary/budget guardrails & audit hash-chain verification |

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
| `PUT` | `/api/v1/items/{itemId}/versions/{versionId}/publish` | DRAFT → PUBLISHED (registry only, no second person required) |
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
| `GET` | `/api/v1/analytics/kosten?from=&to=` | Cost sum per run reference (ADMIN) |
| `GET` | `/api/v1/analytics/laeufe?from=&to=` | Single runs with skill, model and class (ADMIN) |
| `POST` | `/api/v1/analytics/kosten` | Report a run (service token only) |

### Tokens (PAT)

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v1/tokens` | List current user's PATs |
| `POST` | `/api/v1/tokens` | Create PAT (returns full token once). Body: `name` (required, max 255), `expiresAt` (optional ISO-8601 instant). Invalid input → 400. |
| `DELETE` | `/api/v1/tokens/{tokenId}` | Revoke one of the caller's own PATs. Tokens of other users return **404** (same as unknown ids). |

### Tenants & Projects

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v1/tenants/{slug}` | Get tenant metadata |
| `GET` | `/api/v1/tenants/{slug}/projects` | List projects |
| `GET` | `/api/v1/tenants/{slug}/projects/{projectSlug}` | Get project |

### Governed Skill Catalog (`/api/v1/skills`)

| Method | Path | Description |
|---|---|---|
| `GET` | `/api/v1/skills` | Faceted search (`q`, `category`, `level`, `platform`, `verified`, `sort`, `page`, `size`) |
| `GET` | `/api/v1/skills/facets` | Facet counts by category, scope level, and platform |
| `GET` | `/api/v1/skills/trends` | Top trending governed skills |
| `POST` | `/api/v1/skills` | New skill. Shared scopes: creates a submission; personal scope: published at once. Returns `SkillPublicationDto` (see below) |
| `POST` | `/api/v1/skills/ai-draft` | AI draft for title, description and files |
| `GET` | `/api/v1/skills/{name}` | Skill detail, versions, files, ratings, and comments |
| `GET` | `/api/v1/skills/{name}/diff?from=&to=` | Line-by-line diff between two skill versions |
| `POST` | `/api/v1/skills/{name}/like` / `comments` / `issues` | Toggle like, comment, report a problem |
| `PUT` / `DELETE` | `/api/v1/skills/{name}/watch` / `ratings/mine` | Watch a skill, set or remove the own rating |

`SkillPublicationDto`: `name`, `published`, `skillId` (only when published at once), `submissionId`, `submissionKey`, `submissionState`. `POST /api/v1/skills`, `POST /api/v1/discover/import` and `POST /api/v1/rule-proposals/{id}/accept` all return it.

### Personal Skills Workbench (`/api/v1/my-skills`)

| Method | Path | Description |
|---|---|---|
| `GET` / `POST` | `/api/v1/my-skills` | List or create personal skills |
| `PUT` / `DELETE` | `/api/v1/my-skills/{id}` | Update (creates immutable snapshot) or delete personal skill |
| `POST` | `/api/v1/my-skills/chat` / `audit` / `test` / `benchmark` | AI draft chat, security scan, test run and benchmark |
| `POST` | `/api/v1/my-skills/fork/{skillId}` | Copy governed skill into the personal workbench |
| `POST` | `/api/v1/my-skills/{id}/publish-to-team` | Publish to a team scope through a governance submission |

### Submissions, Quality Pipeline & Releases (`/api/v1/submissions`)

| Method | Path | Description |
|---|---|---|
| `GET` / `POST` | `/api/v1/submissions` | List or create skill submissions |
| `POST` | `/api/v1/submissions/{id}/submit` | Run 6-stage quality pipeline + license check & open review |
| `POST` | `/api/v1/submissions/{id}/withdraw` | Withdraw submission |
| `GET` | `/api/v1/submissions/{id}/checks` / `score` / `approvals` / `diff` | Quality findings, traffic-light score, approval state & diff |
| `POST` | `/api/v1/submissions/{id}/decisions` | Submit `APPROVE` / `REQUEST_CHANGES` / `REJECT` (four-eyes enforced; decisions count until the next submit) |
| `POST` | `/api/v1/submissions/{id}/eval-attestation` | Record eval attestation (`ADMIN` / `SECURITY_CHAMPION`) |
| `POST` | `/api/v1/submissions/{id}/publish` | Publish immutable version & sync to `tpr_item` (`ADMIN` / `CURATOR`) |
| `GET` / `POST` | `/api/v1/versions/{versionId}/impact` / `revoke` | Impact analysis & emergency version revoke (`Kill-Switch`) |

### Installations, Eval Lab, Discover, Proposals & AI Governance

| Method | Path | Description |
|---|---|---|
| `GET` / `POST` | `/api/v1/scopes/{scopeKey}/installations` | List or install skills in a scope with SemVer range |
| `GET` | `/api/v1/scopes/{scopeKey}/updates` / `context-budget` / `manifest` / `mcp-config` | Scope update check, token budget, `kanon.yaml` & MCP JSON config |
| `GET` / `POST` | `/api/v1/evals/models`, `runs` / `run` | List approved eval models, run multi-variant benchmarks & view history |
| `GET` / `POST` | `/api/v1/discover/repos` / `import` | Register Git repos (SSRF-guarded), inspect `SKILL.md` & import (shared scopes: as a submission) |
| `GET` / `POST` | `/api/v1/rule-proposals` | Idempotent rule proposal intake & `{id}/accept` (creates a submission) / `{id}/dismiss` triage |
| `GET` / `PUT` | `/api/v1/admin/settings/ai` / `routes/{purpose}` | Dynamic AI route configuration |
| `GET` | `/api/v1/governance/audit/verify` | SHA-256 audit hash-chain verification |
| `GET` | `/api/v1/notifications` / `/api/v1/notifications/stream` | Notification inbox & live SSE stream |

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
| V8 | `V8__analytics_usage_indexes.sql` | Indexes for usage analytics queries |
| V9 | `V9__remove_enforcement.sql` | Drops `tpr_item.enforcement` (enforcement concept removed) |
| V10 | `V10__partial_unique_published_version.sql` | At most one PUBLISHED version per item and channel (partial unique index) |
| V11–V23 | `V11`..`V23` | Item optimistic locking, run costs/lineage, model registry & comparison log, LLM gateway/budgets, SDLC event store, evidence revisions & review indices |
| V24 | `V24__consolidated_skill_governance_schema.sql` | Consolidated schema for teams, scopes, skill catalog, personal skills, discover repos, evals, rule proposals, submissions, installations, notifications, AI routing & audit hash chain (`FORCE ROW LEVEL SECURITY`) |
| V25 | `V25__seed_consolidated_skills.sql` | Seed data for teams, scopes, categories, governed skills, personal skills, eval runs, rule proposals & AI routes |
| V27–V35 | `V27`..`V35` | Service tokens & scopes, rule-proposal source, regression runs, incident close-back, append-only audit log, seed classification, event feed (details in `CLAUDE.md`) |
| V36 | `V36__approval_review_rounds.sql` | Approvals count only for the review round they were given in |
| V37 | `V37__skill_publication_by_submission.sql` | Links personal skills and rule proposals to their submission; records who wrote the current files |
| R | `R__align_app_role_password.sql` | Repeatable migration aligning `tpr_app` password with `TPR_APP_PASSWORD` |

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
├── apps/admin/         Admin portal (Angular 22, standalone components, OnPush, built-in control flow)
│   └── src/app/
│       ├── pages/      login, dashboard, tokens, projects, governance, evidence, members, audit,
│       │               skills-catalog, skill-detail, my-skills, discover, evals,
│       │               rule-proposals, submissions, installations, notifications, ai-governance-admin
│       ├── items/      item browser, detail, CRUD forms
│       ├── subscriptions/ subscription list
│       ├── pipes/      SafeMarkdownPipe
│       └── layouts/    dashboard layout (navbar with live hybrid search + SSE notifications, sidebar)
└── libs/shared/
    ├── auth/           AuthService, AuthGuard, AuthInterceptor
    ├── api/            ItemService, VersionService, SubscriptionService, TokenService, ProjectService, SearchService,
    │                   OrgApiService, SkillCatalogApiService, PersonalSkillApiService, DiscoverApiService,
    │                   EvalApiService, RuleProposalApiService, SubmissionApiService, InstallationApiService,
    │                   NotificationApiService, GovernanceOpsApiService, openAuthorizedSse
    ├── types/          TprItem, TprItemVersion, Subscription, Project, Search, Token & Skill Governance models
    └── ui/             Shared UI components
```

**Key frontend routes:**

| Path | Component | Auth | Description |
|---|---|---|---|
| `/login` | LoginComponent | Public | Sign-in page (Demo accounts Alice/Bob/Carol, OAuth2, PAT) |
| `/admin` | DashboardLayout | AuthGuard | Layout shell with navbar (hybrid search + live notifications) and sidebar |
| `/admin/items` | Item browser | AuthGuard | Filterable MCP items table (tools, prompts, resources) |
| `/admin/items/:id` | Item detail + versions + subscription | AuthGuard | Item inspector with RBAC-protected edit & version publishing |
| `/admin/items/new` | Create item form | AuthGuard | New skill/prompt/tool creation |
| `/admin/subscriptions` | Subscriptions list | AuthGuard | Personal skill opt-ins / opt-outs |
| `/admin/tokens` | TokensComponent | AuthGuard | PAT token generator, one-time reveal, copy & revocation |
| `/admin/projects` | ProjectsComponent | AuthGuard | Team workspaces with 1-click MCP Client Config snippets |
| `/admin/skills` | SkillsCatalogComponent | AuthGuard | Governed skill catalog with faceted search, likes & install actions |
| `/admin/skills/:name` | SkillDetailComponent | AuthGuard | Skill overview, files, diff viewer, usage, ratings & impact analysis |
| `/admin/my-skills` | MySkillsComponent | AuthGuard | Personal skills editor, AI draft SSE studio, lint/eval & team promotion |
| `/admin/discover` | DiscoverComponent | AuthGuard | Git repository discovery, `SKILL.md` preview & catalog import |
| `/admin/evals` | EvalsComponent | AuthGuard | Multi-model / multi-variant skill eval lab & run history |
| `/admin/proposals` | RuleProposalsComponent | AuthGuard | Review queue for event-derived rule proposals |
| `/admin/submissions` | SubmissionsComponent | AuthGuard | Governance submissions queue, checks, diff & approval pipeline |
| `/admin/installations` | InstallationsComponent | AuthGuard | Scope installations, updates, context budget & MCP config |
| `/admin/notifications` | NotificationsComponent | AuthGuard | Inbox & read state for skill/governance notifications |
| `/admin/ai-governance` | AiGovernanceAdminComponent | AuthGuard | ADMIN AI route tuning, audit hash-chain verifier, teams & categories |

## Scope Precedence

**Precedence:** `USER > PROJECT > TENANT`. Within one name, the most specific scope wins.

The enforcement levels (PFLICHT / STANDARD / OPTIONAL) and subscription gating from Stage 1 were removed in V9. Every item in scope is part of the effective set.

---

## References

- [Swagger UI](http://localhost:4200/swagger-ui.html) — interactive API explorer
- [OpenAPI JSON](http://localhost:4200/api-docs) — machine-readable spec
- [Design Spec](docs/superpowers/specs/2026-07-23-tpr-platform-stage1-design.md)
- [Stage 2 Plan](docs/superpowers/plans/2026-07-25-tpr-platform-stage-2.md)
- [Spring AI MCP](https://docs.spring.io/spring-ai/reference/api/mcp/mcp-server-boot-starter-docs.html)
- [PostgreSQL RLS](https://www.postgresql.org/docs/current/ddl-rowsecurity.html)

# TPR-Plattform — Claude Code Configuration

**Project:** Centralized MCP server for Tools, Prompts, and Resources (TPR) management across tenant/project/user scopes.

**Tech Stack:** Java 25 • Spring Boot 4.2.0 • Spring AI 2.1.0 MCP Server • PostgreSQL 16 • Flyway 12.11 • Spring Security 7.2 (PAT + OAuth2) • Spring Data JPA (Hibernate 7) • Testcontainers 2 • Angular 22.3 • Nx 24.1 • TypeScript 6 • Node 24

**Status:** Stage 1 complete. Stage 2 in progress. Upgrade and hardening round of 2026-10-24: `docs/superpowers/plans/2026-10-24-tpr-improvement-plan.md`. Stage 1 design: `docs/superpowers/specs/2026-07-23-tpr-platform-stage1-design.md`.

## Recent Changes (2026-10-24/25)

Restored after commit `89e5387` accidentally truncated this file to 14 lines.

**2026-12-06 — Strikte Klassifikation, Release-Frontmatter & Prometheus-Absicherung (branch `hardening/strict-classification-frontmatter-actuator`):**
- **Seed skills classified (`V32`) & fail-closed `targetModel`:** All 16 seed skills (V2 + V25, incl. JSON `TOOL_DEFINITION`s) carry `classification: INTERNAL`. `ModelRegistryService.extractClassification` also parses JSON `"classification"` fields; missing classification in `McpToolProvider.loadSkill(..., targetModel)`, `PromptSkillAdapter.getPrompt(..., targetModel)`, and `ModelRegistryService.checkCompliance` now fails closed to `RESTRICTED`.
- **Strict YAML frontmatter on releases:** `ReleaseService.parseFrontmatter` rejects invalid, unclosed, or non-mapping YAML frontmatter with `BadInputException` (`FRONTMATTER_INVALID`, HTTP 400) before any bundle or catalog write (`ReleaseServiceFrontmatterTest`, 7 tests).
- **`/actuator/prometheus` secured:** `SecurityConfig` requires either the global `X-Company-Mcp-Token` service token or an `ADMIN`/`PLATFORM_ADMIN` principal (401 anonymous/wrong token, 403 non-admin). `frontend/nginx.conf` proxies only `/actuator/health` and returns 404 for other `/actuator` paths. Verified in `DefaultDenySecurityIntegrationTest` (6), `ReviewEventMetricsIntegrationTest` (3), and CI runtime checks.
- **Verified:** `backend` `mvn -B clean verify` (incl. Checkstyle): 593 tests, 0 failures, 0 errors, 1 skipped; `data-init`: 3/3 passed.

**2026-12-06 — Fail-closed & Aufteilung (merged to `main` via PR #9; `origin/master` deleted):**
- **Missing classification fails closed:** `ModelRegistryService.validateContentCompliance` treats content that names a model but has no classification label as `RESTRICTED` (was `INTERNAL`). (Explicit `targetModel` also switched to `RESTRICTED` with `V32` above.)
- **Audit log append-only (`V31`):** `tpr_app` keeps only SELECT/INSERT on `governance_audit_log`; a trigger rejects UPDATE/DELETE/TRUNCATE (same pattern as `sdlc_event`, V20). Tamper tests use `BaseIntegrationTest.ownerConnection()` with `session_replication_role = replica`.
- **Split:** `IncidentFeedbackService` → `IncidentForwarder` (ai-learning/SpecLab) + `SpecCandidateResolver`; `SubmissionService` → `SubmissionReviewCommentService` (controller calls it directly) + `MergeRequestStatusSync` (used by `MrStatusPoller`); `EvidenceBuilder` → `EvidenceGaps` + `EvidencePayload`; `QualityChecks` delegates the LICENSE and SEMVER stages to `LicenseCheck` and `SemverCheck` (`SkillFrontmatter` reads the YAML header).
- **New tests:** `LicenseAndSemverCheckTest` (14), `IncidentForwarderTest` (6), `SubmissionReviewAndMrPollCharacterizationTest` (4), 3 in `ModelRegistryTest`, 2 in `GovernanceAuditChainIntegrationTest`.
- **Verified:** `backend` `mvn -B clean verify` (incl. Checkstyle): 581 tests, 0 failures, 0 errors, 1 skipped.

**2026-12-04 — CI complete and green (on `main`):** Checkstyle build gate, `data-init` tests, `npm audit`, Trivy (high/critical), Docker build with runtime checks (health, default-deny, security headers) and Playwright E2E in `.github/workflows/ci.yml`. WS-10 `incident.closed` (V30) and `SkillVersionService` merged. The private repo is reachable with the `gh` account `Arnold1307` (see `TODO.md`).

**2026-12-03 — Java 25 / Spring Boot 4.2.0 / Spring AI 2.1.0 / Angular 22.3 & Security-Updates (branch `chore/update-deps-java25-boot42`, Commits `515f70a` und `84cb18e`, nicht gepusht):**
- **Backend & Data-Init (`backend/pom.xml`, `data-init/pom.xml`, `backend/Dockerfile`, `.github/workflows/ci.yml`):** Java `21` -> `25` (`eclipse-temurin:25-jre-alpine`, `maven:3.9-eclipse-temurin-25`, Enforcer `[25,)`), `spring-boot-starter-parent` `4.1.2` -> `4.2.0` (Tomcat `11.0.27`, Spring Security `7.2.0`, Flyway `12.11.0`, PostgreSQL `42.7.14`, Netty `4.2.20.Final`), `spring-ai-bom` `2.0.2` -> `2.1.0`, `springdoc-openapi-starter-webmvc-ui` `3.1.1` -> `3.2.1`, `okio`/`okio-jvm` `3.16.4` -> `3.18.2`, `commons-compress` `1.26.1` -> `1.28.0`, `wiremock-standalone` `3.13.1` -> `3.13.2`, EOL `com.openhtmltopdf:openhtmltopdf-pdfbox:1.0.10` ersetzt durch `io.github.openhtmltopdf:openhtmltopdf-pdfbox:1.1.114` (Apache PDFBox `3.0.8`).
- **Frontend (`frontend/package.json`, `frontend/package-lock.json`, `item-detail.component.ts`):** Angular `22.3.0`, Nx `24.1.0`, ESLint `10.0.1`, `angular-eslint` `22.8.0`, `typescript-eslint` `^8.74.0`, `@playwright/test` `^1.65.2`; npm `overrides` (`http-proxy-middleware: 4.2.2`, `terser: 5.51.4`, `glob: 14.0.6`, `minimatch: 11.0.9`) schließen alle 21 transitiven devDependency-Advisories (`npm audit` = 0 Vulnerabilities); redundante Zuweisung in `item-detail.component.ts` für ESLint 10 (`no-useless-assignment`) bereinigt.
- **Nginx Hardening (`frontend/Dockerfile`, `frontend/nginx.conf`):** `nginx:1.28-alpine`, `server_tokens off`, explizite Security-Header (`X-Content-Type-Options`, `X-Frame-Options`, `Referrer-Policy`, `Permissions-Policy`) auf `server`-Ebene sowie in `location`-Blöcken mit eigenen `add_header`-Direktiven. Zusätzlich `Content-Security-Policy` für die SPA-Auslieferung (Index und Fallback, nicht für Backend-Routen wegen Swagger UI). Damit die Policy ohne `'unsafe-inline'` für Skripte auskommt, setzt der Admin-Build `optimization.styles.inlineCritical: false` (`apps/admin/project.json`), sonst würde Beasties ein Inline-Skript erzeugen. Geprüft: Browser-Probe auf sechs Admin-Seiten ohne CSP-Verletzung, E2E 6/6.
- **Verifikation:** `backend` `mvn -B test` (543 Tests, 0 Failures/Errors, 1 Skipped), `data-init` `mvn -B test` (3 Tests), Frontend `npm audit` (0), `npm run lint` (4/4), `npm test` (5/5), `npm run build` (2/2), Live-Docker-Compose (`tpr-postgres`, `tpr-backend`, `tpr-frontend` healthy), Playwright E2E (`6/6` passed).

**2026-12-03 — Tests & Modul-Aufteilung (branch `hardening/fail-closed-security-and-docs`):**
- **Audit hash chain tested:** `GovernanceAuditChainIntegrationTest` (3 tests) covers a valid chain after writes, detection of an altered row at that exact `seq`, and the `{}` fallback for unserializable details. The scheduled chain check logs failures at ERROR.
- **`SkillCatalogService` split (1269 → 641 lines):** `SkillSocialService` (likes, watches, comments, ratings, issues), `SkillSearchService` (search, facets, trends) and `SkillFileService` (files, diff, ZIP export). The controller calls them directly. Shared helpers and SQL fragments stay in `SkillCatalogService`.
- **Characterization tests:** `SkillSearchCharacterizationTest` (12 tests) pins sort orders, paging limits, filters and the facet/search consistency.
- **Silent failure paths now log:** `ReleaseService` (frontmatter and metadata JSON, WARN), `InstallationService.upgradeAll` (per-item WARN, loop continues), `SemanticEmbeddingIndexer` (unreadable stored embedding, WARN, row skipped), `NotificationEventListener` (DEBUG raised to WARN). Behaviour is unchanged. `ReleaseServiceFrontmatterTest` (4 tests) pins the tolerant parsing and the warnings.
- Open decision in `TODO.md`: strict frontmatter for releases. (Append-only audit log: done in V31.)

**2026-12-02 — Hardening & Doku (branch `hardening/fail-closed-security-and-docs`, pushed 2026-12-03):**
- **Default-deny:** `SecurityConfig` ends with `anyRequest().denyAll()`. Anonymous requests outside the allowlist get 401. Public on purpose: `/actuator/health/**`, `/actuator/prometheus`, `/llm/**` (controllers check `X-Company-Mcp-Token` themselves), `/error`. Test: `DefaultDenySecurityIntegrationTest`.
- **Data classification fail-closed:** `ModelRegistryService.extractClassification` maps an unknown label to `RESTRICTED`. Since 2026-12-06 a missing label next to a model also means `RESTRICTED`.
- **Dev Postgres** in `docker-compose.yml` is bound to `127.0.0.1:5432`.
- **YAML guard:** `ApplicationYamlTest` rejects duplicate keys in `application.yml` (the cause of the earlier 342 failing integration tests).
- ~~CI is red since 2026-11-27~~ — fixed: secret `CONTRACTS_READ_TOKEN` is set, CI green since 2026-12-04.

**Security (2026-11-16):** CSRF protection is active again for browser sessions (OIDC login). `SecurityConfig.requiresCsrfProtection` enforces the `X-XSRF-TOKEN` header for state-changing requests that carry a session and no `Authorization` header. PAT clients (`Bearer ccr_…`) and session-less service calls (`X-Company-Mcp-Token`) are exempt. The Angular client sends the header automatically for relative URLs (Docker and prod); the dev build uses an absolute backend URL, which Angular does not cover. Tests: `CsrfProtectionIntegrationTest`, `SecurityConfigCsrfPolicyTest`.

**Hardening (2026-10-24):** DB-pushed item filtering in `TprItemRepository`; N+1 removed in `TprResolver` (bulk version prefetch); `ProductionSecurityValidator` refuses to boot profiles `prod`/`production` with the default Entra client secret `change-me`, the default DB password `tpr_app` or the default Flyway password `tpr`; RBAC gate on version creation (`403`); length validation in `ItemService.update`. Frontend: PAT self-service (`/admin/tokens`), projects with 1-click `mcpServers` snippets (`/admin/projects`), live hybrid search in the navbar. Windows: `NX_SOCKET_DIR=C:/temp/nx` in `frontend/.env`.

**2026-10-25:**
- Item pagination (`Pageable`, headers `X-Total-Count` / `X-Total-Pages`), version diff viewer (LCS), item export bundle (JSON) and bundle import
- Optimistic locking on `tpr_item` (`V11__add_item_version_column.sql`, `@Version`, HTTP 409 on conflict)
- Security: version must belong to the item in the path (cross-item IDOR closed); `RateLimitingWebFilter` on `/api/v1/tokens` and `/mcp/**` (HTTP 429); `last_used_at` written at most once per minute; `ResolutionCache` partitioned by tenant with max size
- `skill_search` returns item descriptions
- Effective MCP Set Preview on `/admin/projects` (winning scope USER > PROJECT > TENANT)
- Version Lifecycle Studio UI, cross-tenant slug validation
- **2026-11-16 — Consolidation & Hardening:** `company-skill-path` (`Arnold1307/company-skill-path`) and `KANON` (`Arnold1307/KANON`) are archived on GitHub (`isArchived: true`, read-only). Their functionality now lives in this repo: `personalskill/`, `skillcatalog/`, `discover/`, `eval/`, `ruleproposal/`, `ai/` (from skill-path) and `governance/`, `org/` (from KANON). Schema in Flyway V24–V25 + `R__align_app_role_password.sql`.
  - **Rate-Limiting Proxy Hardening:** `server.forward-headers-strategy: native` enabled in `application.yml`; `RateLimitingWebFilter` and `RateLimitFilter` use `request.getRemoteAddr()` instead of spoofable raw `X-Forwarded-For` headers.
  - **Native `pgvector` Cosine Search:** `SemanticEmbeddingIndexer.nearestSkills()` executes `1 - (se.embedding <=> cast(? as vector)) >= 0.15` directly in PostgreSQL when `pgvector` is installed, with automatic JSONB fallback.
  - **SSE Reconnect & UX Safety:** `openSseStream` (`sse-client.ts`) supports exponential-backoff reconnect on network/5xx errors; `/admin/skills` syncs filter/pagination state with URL query params; destructive actions (version revoke, submission withdraw, installation uninstall) require two-step inline confirmation; `/admin/evals` supports editing both `mustContain` and `mustNotContain` assertions.
  - **Verified Test Baseline (2026-12-02):** Backend `mvn test` 543 tests, 0 failures, 0 errors, 1 skipped (full run on 2026-12-03; includes the default-deny, classification, YAML guard, exception-handler, skill-catalog characterization and version tests, and the governance audit hash-chain tests); previous baseline 2026-11-16: 153 tests. Frontend 5 Nx projects (lint + Jest unit tests + production build all green); Playwright E2E (`frontend/e2e/skill-hub.spec.ts`) 6/6 passed against the live Docker Compose stack.

Open items: `TODO.md`. Improvement plan: `docs/superpowers/plans/2026-10-24-tpr-improvement-plan.md`.

---

## Quick Start

### Prerequisites
- Java 25 (with `spring.threads.virtual.enabled: true`)
- Maven 3.8+ (or use `mvnw`/`mvnw.cmd`)
- Docker & Docker Compose (for containerized PostgreSQL + app)
- Git

### Option A: Full Stack with Docker Compose (Recommended)

**1. Start the whole stack (postgres + backend + frontend)**
```bash
docker compose up -d --build
```
- PostgreSQL (`pgvector/pgvector:pg16`) runs on `localhost:5432` (DB/user/password: `tpr`/`tpr`/`tpr`)
- Backend (Spring Boot) runs on `http://localhost:8080`
- Frontend (Angular portal) runs on `http://localhost:4200`
- Flyway migrations run automatically on backend startup
- Health checks gate the startup order: postgres → backend → frontend

**2. Open the portal**

Go to `http://localhost:4200`. The Docker bundle enables demo mode, so the login
page offers one-click sign-in as Alice (Admin), Bob (Editor), or Carol (Viewer).

**3. Verify the backend directly**
```bash
curl -H "Authorization: Bearer ccr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa" http://localhost:8080/api/v1/items
```

**4. View logs**
```bash
docker compose logs -f backend
```

**5. Stop the stack**
```bash
docker compose down
```
Remove persistent data as well:
```bash
docker compose down -v
```

### Option B: Local Development (Without Docker)

Backend and frontend are separate projects and run independently.

**1. Start PostgreSQL**
```bash
docker compose up -d postgres
```
Postgres runs on `localhost:5432`, DB/user/password all `tpr`.

**2. Backend — build, test, run** (from `backend/`)
```bash
cd backend && ./mvnw clean test
```
```bash
cd backend && ./mvnw spring-boot:run
```
Backend starts on `http://localhost:8080`.

**3. Frontend — install and serve** (from `frontend/`)
```bash
cd frontend && npm ci
```
```bash
cd frontend && npm start
```
Dev server starts on `http://localhost:4200` and proxies `/api`, `/mcp`, `/llm`, `/oauth2`, and `/login` to `:8080` via `apps/admin/proxy.conf.json`.

**4. Access the REST API**
```bash
curl -H "Authorization: Bearer ccr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa" http://localhost:8080/api/v1/items
```
Use one of the seed tokens: `ccr_aaaa...` (alice), `ccr_bbbb...` (bob), `ccr_cccc...` (carol).

---

## Architecture Overview

### Layered Design
- **`config/`**: Spring Security (PAT + OIDC + CSRF cookie policy), rate limiting (`RateLimitingWebFilter`), virtual-thread executor, MCP transport provider config
- **`iam/`**: Identity/access — tenants, projects, users, roles, PAT tokens
- **`catalog/`**: Classic TPR items, versions (with lifecycle), subscriptions
- **`resolution/`**: Protocol-free resolver (computes effective item sets per user+project)
- **`mcp/`**: MCP adapter — `skill_search` and `load_skill` meta-tools, context filter, auth service
- **`portal/`**: REST API controllers (items, versions, subscriptions, tokens, resolve, catalog sync)
- **`gateway/`**: OpenAI/Anthropic-compatible LLM gateway (`/llm/v1/chat/completions`, `/messages`, `/embeddings`, `/models`), alias registry, Euro budget guard, run ledger. Alias `test` is off unless `gateway.test-mode.enabled` is true, and stays off for profiles `prod`, `production`, and `kubernetes`. Prepared replies live in `src/test/resources/gateway/fixed-replies/`, not on the runtime classpath. The Spring profile `test` does not enable them.
- **`evidence/` & `incidents/` & `metrics/`**: SDLC event intake (`/api/v1/events`), release evidence bundles (JSON/HTML/PDF), Alertmanager webhook, DORA metrics
- **`org/`**: Consolidated organization hierarchy — teams, categories, scopes (`COMPANY`/`PROJECT`/`PERSONAL`)
- **`skillcatalog/`**: Governed skill catalog (`/api/v1/skills`), versions, diffs. Search, facets and trends live in `SkillSearchService` (hybrid FTS + native `pgvector` RRF); files, diff and ZIP export in `SkillFileService`; social features (likes, watches, comments, ratings, issue reports) in `SkillSocialService`. The controller calls them directly. Visibility checks and the shared SQL fragments stay in `SkillCatalogService`.
- **`personalskill/`**: Personal skill workbench (`/api/v1/my-skills`), immutable version snapshots, AI draft SSE chat, benchmark & ZIP export
- **`discover/`**: GitHub/GitLab repository discovery (`/api/v1/discover`) with SSRF protection & skill import (shared scopes: as a submission)
- **`eval/`**: Multi-model / multi-variant skill evaluation runner (`/api/v1/evals`) with `mustContain` / `mustNotContain` assertions
- **`ruleproposal/`**: Idempotent rule proposal intake (`/api/v1/rule-proposals`) & accept/dismiss triage (accept creates a submission)
- **`governance/`**: Submissions (`/api/v1/submissions`), 6-stage quality pipeline + license check (SSE), four-eyes approvals, eval attestation, immutable tarball releases, emergency revoke (`Kill-Switch`), scope installations (`/api/v1/scopes/{scopeKey}/installations`), SSE notifications (`/api/v1/notifications`), SHA-256 audit hash chain on an append-only `governance_audit_log` (V31). Review comments live in `SubmissionReviewCommentService`, the MR status poll in `MergeRequestStatusSync`
- **`ai/`**: Dynamic AI route configuration (`/api/v1/admin/settings/ai`), data-boundary & daily budget guardrails (`AiGatewayService`)
- **`telemetry/`**: Usage event recording (async, fire-and-forget on virtual threads)

### Data Flow
1. **Request** → Spring Security extracts PAT token or OAuth2 session (with CSRF check on session-authenticated mutations)
2. **Auth** → `PatAuthenticationManager` validates token hash, loads user/roles, activates RLS tenant context
3. **RLS** → PostgreSQL `SET LOCAL app.current_tenant_id` isolates rows per tenant across all tenant tables
4. **Resolver / Services** → Computes effective item set (`USER > PROJECT > TENANT`) or executes governed skill workflows
5. **Response** → REST API, SSE stream, or MCP tools return resolved items/events

### Key Constraints
- **Scope precedence:** USER > PROJECT > TENANT. Enforcement levels were removed in V9.
- **Single published version:** at most one PUBLISHED version per item and channel (DB partial unique index, V10).
- **Immutable versions:** DRAFT → PUBLISHED → DEPRECATED → ARCHIVED (only one PUBLISHED per channel)
- **Four-eyes governance:** Submission author cannot approve their own submission (`authorId != reviewerId`), and nobody approves files they wrote last (`submission.content_by`). New skills for shared scopes always go through a submission (`SkillPublisher`), only the personal scope publishes directly; publishing requires an eval attestation and `ADMIN`/`CURATOR` role.
- **5-minute cache TTL** on resolved sets per (userId, projectId), partitioned by tenant with max-size eviction
- **Virtual-thread execution** — Spring MVC + JPA operations run directly on Java 25 virtual threads (`spring.threads.virtual.enabled: true`)
- **Default-deny security:** new endpoints outside `/api/**` are refused for anonymous callers unless listed in `SecurityConfig`. Add an explicit `permitAll` only with a comment that says why it is public.

---

## Development Workflow

### TDD Pattern (Recommended)
1. Write failing test first
2. Run test to verify failure
3. Implement production code (minimal)
4. Run test to verify pass
5. Commit with message: `feat: description`

Example:
```bash
./mvnw test -Dtest=SomeIntegrationTest#someTestMethod
# [FAIL]
# [implement code]
./mvnw test -Dtest=SomeIntegrationTest#someTestMethod
# [PASS]
git add -A && git commit -m "feat: implement feature"
```

### Running Specific Tests

Backend (from `backend/`):
```bash
cd backend && ./mvnw test -Dtest=TprResolverIntegrationTest
```
Other suites: `MigrationTest`, `RepositoryIntegrationTest`,
`AuthenticationIntegrationTest`, `CatalogServiceIntegrationTest`,
`RestApiIntegrationTest`, `McpIntegrationTest`.

Frontend (from `frontend/`):
```bash
cd frontend && npx nx run-many --target=test --all
```

### Adding a New Feature
1. **Plan:** Update spec/design doc if scope changes
2. **Task brief:** Extract from plan or write new brief
3. **Implement:** TDD (test-first)
4. **Test:** Run full suite to check regressions
5. **Commit:** `git commit -m "feat: description"`
6. **Review:** Request code review or run local checks

---

## Database & RLS

### Flyway Migrations
- **V1__schema.sql:** 9 tables (tenant, project, app_user, role_binding, personal_access_token, tpr_item, tpr_item_version, subscription, tpr_usage) + RLS policies
- **V2__seed_testdata.sql:** Seed matrix (tenant papplic, users alice/bob/carol, 9 items, 2 subscriptions)
- **V3__fix_rls_empty_tenant_context.sql:** NULLIF wrapper for `current_setting()` reset bug
- **V4__pat_owner_bypass_for_app_role.sql:** Transfer `personal_access_token` ownership to `tpr_app` for RLS bypass
- **V5__provision_app_role.sql:** Non-superuser login role `tpr_app` (DML grants only)
- **V6__add_app_role_and_oauth2_id.sql:** `app_user.app_role` + `oauth2_id` for OIDC provisioning
- **V7__add_pgvector_search.sql:** Hybrid search — optional pgvector `embedding vector(1536)` + IVFFlat index (skipped when the extension is unavailable), plus an always-on `content_fts` generated tsvector column + GIN index
- **V8__analytics_usage_indexes.sql:** Indexes for usage analytics queries
- **V9__remove_enforcement.sql:** Drops `tpr_item.enforcement`
- **V10__partial_unique_published_version.sql:** Unique index on `(item_id, channel)` WHERE `lifecycle = 'PUBLISHED'`
- **V11__add_item_version_column.sql:** `opt_lock_version` on `tpr_item` for optimistic locking (HTTP 409)
- **V15__model_comparison.sql:** `tpr_model_comparison` (RLS). Comparison log per tenant; only metrics are stored, no prompt, input or output. `GET /models/comparisons?tenantId=` lists up to 500 entries (service token).
- **V14__tenant_model_registry.sql:** `tpr_model_approval` (RLS, seeded for tenant `papplic`). Missing entry = not approved.
- **V12__run_cost.sql / V13__run_cost_lineage.sql:** `tpr_run_cost` (RLS) for reported cost per `laufRef`; V13 adds optional `skill_hash`, `model_id`, `data_classification` per run
- **V12_1__audit_event.sql:** `audit_event` table per tenant (indexed by tenant and time, FORCE RLS)
- **V16__gateway_alias_registry.sql:** Gateway alias registry and provider allowances per data class (alias × tenant × classification → approved model)
- **V17__gateway_run_ledger.sql:** Gateway run-ledger fields on `tpr_run_cost`; no prompt or response plaintext, only optional `prompt_sha256`
- **V18__llm_budget.sql:** Euro budget per tenant × project × calendar month
- **V19__gateway_embedding_alias.sql:** Embedding alias for the OpenAI-compatible `/llm/v1/embeddings` endpoint
- **V20__sdlc_event_store.sql:** Append-only `sdlc_event` store for sdlc-event/v1 (idempotent on `event_id`; no UPDATE/DELETE grant plus a trigger)
- **V21__evidence_revision.sql:** Evidence revisions: every build is a new row (`revision` = last + 1), chained via `previous_hash`
- **V23__review_event_metrics_index.sql:** Index for the tenant/source/event/time window used by the review-event exporter
- **R__align_app_role_password.sql (repeatable):** Sets the password of `tpr_app` from `TPR_APP_PASSWORD` (Flyway placeholder `tpr_app_password`, default `tpr_app`). Re-runs whenever the configured password changes, so it also applies to existing databases.
- **V24__consolidated_skill_governance_schema.sql / V25__seed_consolidated_skills.sql:** Consolidated skill-platform schema (catalog, personal skills, discover, evals, rule proposals, submissions, installations, notifications, AI routing & audit hash chain; `FORCE` RLS) and its seed data
- **V27__tenant_service_tokens.sql:** `tpr_service_token` (RLS, token stored as SHA-256 hash only) and the SECURITY DEFINER function `tpr_resolve_service_token(hash)`, which maps a presented token to its tenant before a tenant context exists
- **V28__rule_proposal_source_company_brain.sql:** Rule-proposal source moves from the former wiki to company-brain (ADR-003)
- **V29__regression_run.sql:** Regression runs for model changes (`model.changed`) and skill publishing (`skill.publish_requested`, WS-11)
- **V30__incident_closed.sql:** Incident close-back channel (`incident.closed`, WS-10): idempotent storage per tenant and event/incident
- **V31__governance_audit_log_append_only.sql:** `tpr_app` loses UPDATE/DELETE/TRUNCATE on `governance_audit_log`; trigger rejects changes
- **V32__classify_seed_skills.sql:** Adds explicit `classification: INTERNAL` to all 16 seed skills (V2 + V25), sample submission, and rule proposal so `targetModel` checks can fail closed to `RESTRICTED`
- **V33__service_token_scopes.sql:** Scopes (`events.read`, `events.read.all`) on `tpr_service_token`
- **V34__sdlc_event_feed_sequence.sql:** Per-tenant sequence `seq` on `sdlc_event` for the event feed
- **V35__sdlc_event_feed_consumer_metrics.sql:** Poll state per feed consumer (`sdlc_event_feed_consumer_state`)
- **V36__approval_review_rounds.sql:** `approval.superseded_at`; every new submit starts a new review round. Submissions that were `APPROVED` with outdated decisions go back to `IN_REVIEW`
- **V37__skill_publication_by_submission.sql:** `personal_skill.submission_id`, `rule_proposal.accepted_submission_id` and `submission.content_by` (who wrote the current files)
- **Gaps:** there is no V22 and no V26 file. The app-role password is set only by `R__align_app_role_password.sql`.

### RLS Policies
- **ENABLE + FORCE** on: project, app_user, role_binding, tpr_item, tpr_item_version, subscription, tpr_usage
- **ENABLE only** (no FORCE) on: personal_access_token (allows initial PAT lookup without tenant context)
- Policy: `USING (tenant_id = NULLIF(current_setting('app.current_tenant_id', true), '')::uuid)`
- Activation: `TenantContext.activate(tenantId)` calls `set_config('app.current_tenant_id', '<uuid>', true)`

### Seed Data
**Tenant:** papplic (a1a1a1a1-0000-4000-8000-000000000001)

**Users:**
- alice (c3c3c3c3-0000-4000-8000-000000000001) — ADMIN on TENANT
- bob (c3c3c3c3-0000-4000-8000-000000000002) — EDITOR on demo-shop, VIEWER on backend-api
- carol (c3c3c3c3-0000-4000-8000-000000000003) — No project roles

**Projects:**
- demo-shop (b2b2b2b2-0000-4000-8000-000000000001)
- backend-api (b2b2b2b2-0000-4000-8000-000000000002)

**PAT Tokens (test use only):**
- alice: `ccr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa`
- bob: `ccr_bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb`
- carol: `ccr_cccccccccccccccccccccccccccccccccccccccc`

See `TestSeeds.java` for UUID constants.

---

## Known Issues & Recommendations

### Task 7 Review Findings (FIXED ✅ commit d75b34c)

**All critical and important issues have been resolved:**
- ✅ **Tenant-isolation bypass**: `McpToolProvider` now uses `principal.tenantId()` instead of client-supplied headers
- ✅ **Project-slug RLS failure**: `McpConfig` now activates tenant context before project table queries
- ✅ **Transport-wiring tests**: Added WebTestClient HTTP tests exercising full MCP protocol path
- ✅ **Telemetry persistence**: Added test assertions verifying SEARCH/LOAD events recorded in tpr_usage table
- ✅ **Error handling**: Added comprehensive null-checks and exception wrapping for missing/invalid context headers

Changes summary: McpToolProvider.java (+28 lines), McpConfig.java (+25 lines), McpIntegrationTest.java (+152 lines)

### REST API Quality Recommendations (Task 6 Review)
- Request validation missing (no DTO validation, bare Map<String, String>)
- Enum parsing not fail-safe (catches enum.valueOf but not JSON deserialization)
- ~~GlobalExceptionHandler incomplete (no catch-all for generic exceptions)~~ — resolved: `@ExceptionHandler(Exception.class)` logs and answers 500 (unit test: `GlobalExceptionHandlerTest`)
- SubscriptionController routing inconsistent (inline paths instead of class-level @RequestMapping)

---

## REST API Endpoints

All endpoints require `Authorization: Bearer ccr_...` header. Base path: `/api/v1`

### Items
- `GET /items` — List all items (filter by ?type=TOOL|PROMPT|RESOURCE)
- `GET /items/{itemId}` — Get single item
- `POST /items` — Create item (body: name, displayName, description, type, scopeType, scopeId)
- `PUT /items/{itemId}` — Update item (body: displayName, description)
- `DELETE /items/{itemId}` — Delete item (rejected if active subscriptions exist)

### Versions
- `GET /items/{itemId}/versions` — List versions for item
- `GET /items/{itemId}/versions/{versionId}` — Get version
- `POST /items/{itemId}/versions` — Create version (body: versionNumber, contentType, content)
- `PUT /items/{itemId}/versions/{versionId}/publish` — DRAFT → PUBLISHED (auto-deprecates previous); no second person required here
- `PUT /items/{itemId}/versions/{versionId}/deprecate` — PUBLISHED → DEPRECATED
- `PUT /items/{itemId}/versions/{versionId}/archive` — DEPRECATED → ARCHIVED

### Subscriptions
- `GET /subscriptions` — List user's subscriptions
- `PUT /items/{itemId}/subscription` — Opt in/out (body: optedIn=true|false)
- `DELETE /items/{itemId}/subscription` — Remove subscription

### Tenants & Projects (Read-Only in Stage 1)
- `GET /tenants/{slug}` — Get tenant metadata
- `GET /tenants/{slug}/projects` — List projects for tenant
- `GET /tenants/{slug}/projects/{projectSlug}` — Get project metadata

### Tokens
- `GET /tokens` — List user's PATs (prefix + name + expiry)
- `POST /tokens` — Create PAT (body: name required, max 255; expiresAt optional ISO-8601). Returns full token once. Invalid input → 400.
- `DELETE /tokens/{tokenId}` — Revoke one of your own PATs. Another user's token returns 404, the same as an unknown id (no existence oracle).

### Service tokens (`X-Company-Mcp-Token`)
- `ServiceTokenGuard.matches(token)`: global token `COMPANY_MCP_SERVICE_TOKEN` only. Used by endpoints without an explicit tenant (catalog sync, dashboard, gateway).
- `ServiceTokenGuard.allowsTenant(token, tenantId)`: global token, or a tenant token whose tenant equals `tenantId`. Used by `GET|POST /api/v1/models/comparisons`, `POST /api/v1/analytics/kosten`, `POST /api/v1/events` (`X-SDLC-Tenant-Id`) and `POST /api/v1/rule-proposals` (`X-Tenant-Id`, default tenant otherwise).
- Admin (ADMIN role of the tenant): `POST /api/v1/admin/service-tokens` `{name}` returns the token once (prefix `cst_`); `GET` lists (no values); `DELETE /{id}` revokes (404 if unknown or already revoked).

### Events (WS-06, sdlc-event/v1)
- `POST /api/v1/events` — sdlc-event/v1 intake from service senders. Headers: `X-Company-Mcp-Token` (ServiceTokenGuard, not a PAT) and `X-SDLC-Tenant-Id`. Answers with a sdlc-receipt/v1 body (`accepted` 201, `duplicate` 200 for the same event_id with identical content, `rejected` 400 for `SCHEMA_INVALID`, 409 `EVENT_ID_CONFLICT` for the same event_id with different content). Storage: table `sdlc_event` (V20), RLS per tenant, append-only (no UPDATE/DELETE grant plus trigger). Validation uses `de.sdlc:sdlc-contracts:2.2.0`; the CI workflow pins tag `v2.2.0`.
- `GET /api/v1/events/{eventId}` — Lesepfad für den Golden-Path-Schritt 7 (WS-25). Gleiche Authentisierung wie der Empfang (`X-Company-Mcp-Token`, `X-SDLC-Tenant-Id`). Antwort 200 mit `event_id`, `event_type`, `receiver`, `received_at`; 404 `not_found` für unbekannte und fremde IDs (RLS); 401 ohne gültigen Dienst-Token. Öffentlich in `SecurityConfig` nur mit `permitAll`, die Prüfung macht der Controller.
- `GET /api/v1/events` — WS-24 Feed, lokal umgesetzt (18.12., noch nicht gepusht). Mandant und Berechtigungen kommen aus einem tenant-scoped Dienst-Token. `events.read` verlangt einen Ereignistypfilter; `events.read.all` erlaubt ungefiltertes Lesen. Parameter: `types`, `after`, `limit` (1–500), `service`, `environment` (Payload-Feld) und `spec_ref`. Antwort: `events`, `next_cursor`, `has_more`; die `seq` wird pro Mandant unter einem transaktionsgebundenen Advisory Lock vergeben, damit bestätigte Ereignisse nicht durch später committete Transaktionen hinter einen bereits gelesenen Cursor rutschen.
- Tenant-scoped Dienst-Tokens speichern nur SHA-256-Hashes. Admins können für einen Konsumenten die bekannten Scopes `events.read` und `events.read.all` vergeben; unbekannte Scopes werden abgewiesen. Der globale Kompatibilitätstoken darf den Feed nicht lesen.
- Feed-Metriken/15-Minuten-Alarm, 1-Mio.-Lastmessung und getestete Java-/Python-Clients sind noch offen.
- Metric `sdlc_event_schema_violations_total{type,source}` (Micrometer `sdlc_event_schema_violations`, WS-25 T7): counts every `rejected`/`SCHEMA_INVALID` submission. Labels that do not match a narrow pattern (`type` `[a-z][a-z0-9_.]{0,63}`, `source` `[a-z0-9_-]{1,40}`) are recorded as `unknown`. Scraped only via the secured `/actuator/prometheus`.

### Analytics (Dashboard)
- `GET /analytics/top-items?limit=10&from=2026-01-01&to=2026-12-31` — most-used items, ranked by event count (`from`/`to` optional, inclusive, default last 30 days)
- `GET /analytics/daily-activity?from=...&to=...` — event counts per UTC day (sparse: days without events are omitted)
- `GET /analytics/user-activity?limit=10` — per-item usage for the authenticated user (always self-scoped; no `userId` parameter)
- `GET /analytics/stats` — tenant roll-up (items, versions, users, events, active subscriptions)
- `GET /analytics/kosten?from=&to=` — cost sum per `laufRef` (ADMIN only). `POST /analytics/kosten` — report a run (service token `X-Company-Mcp-Token`; body `tenantId`, `laufRef`, `costEur`, optional `skillHash`, `modelId`, `dataClassification`)
- `GET /models/approved?classification=` and `GET /models/check?model=&classification=` — any signed-in user. `GET /models/registry` and `PUT /models/registry` (body: modelId, displayName, provider, maxClassification, hostingType, description, active) — ADMIN only
- `GET /analytics/laeufe?from=&to=` — single runs with skill, model and class (ADMIN only, max 500)

All analytics queries are aggregate SQL executed under an active RLS tenant context, so a caller only ever sees its own tenant.

### Resolve (Preview Effective Set)
- `GET /resolve?projectSlug={slug}` — Returns resolved items for user + project context

### Search (Hybrid: pgvector + Full-Text)
- `GET /search?q={query}&projectSlug={slug}&limit={n}` — Hybrid search over PUBLISHED versions of the caller's tenant. Returns `[{itemId, versionId, itemName, score, snippet}]`.
- Vector leg (cosine similarity) runs only when pgvector is installed **and** an embedding provider is configured; otherwise results come from PostgreSQL full-text search alone.
- Embedding provider config: `search.embedding.{api-key,url,model,dimensions,auth-style}` (env: `SEARCH_EMBEDDING_API_KEY`, `SEARCH_EMBEDDING_URL`, …). The Anthropic key (`anthropic.api-key`) is **not** used for embeddings. Embeddings are active only when both `api-key` and `url` are set; the URL has no default. See the `EmbeddingService` javadoc.
- `SearchIndexScheduler` backfills missing embeddings hourly (`search.indexing.enabled`, disabled in the `test` profile).

---

## MCP Server Usage

### Local Testing with `.mcp.json`

Add to your `.mcp.json`:
```json
{
  "mcpServers": {
    "tpr": {
      "type": "http",
      "url": "http://localhost:8080/mcp/t/papplic/p/demo-shop",
      "headers": {
        "Authorization": "Bearer ccr_aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"
      }
    }
  }
}
```

Then use in Claude:
- `/skill_search query` — Search effective set
- `/load_skill name` — Load full content
- Prompts and resources available via `/prompts/list` and `/resources/list` (Stage 2+)

### URL Routes
- `/mcp/t/{tenantSlug}/p/{projectSlug}` — Project-scoped resolution
- `/mcp/t/{tenantSlug}` — Tenant-only resolution (projectId = null)

Both routes require `Authorization: Bearer ccr_...` header.

---

## Common Tasks

### Adding a New Item Type (Enum)
1. Add to `ItemType.java` (or `ContentType`, `Enforcement`, etc.)
2. Update V1 schema if adding to SQL enum
3. Add test cases with new type
4. Commit: `feat: add ItemType.XYZ`

### Adding a New Resolver Test Scenario
1. Seed new users/items/subscriptions in V2 seed data
2. Add test method to `TprResolverIntegrationTest`
3. Verify 4 resolver scenarios still pass
4. Commit: `test: add resolver scenario for ...`

### Extending REST API
1. Add controller method (or new controller)
2. Add DTO if complex request/response
3. Update `GlobalExceptionHandler` if new error cases
4. Write integration test in `RestApiIntegrationTest`
5. Commit: `feat: add /api/v1/... endpoint`

### Deploying Stage 1
1. ✅ Task 7 critical and important fixes applied (commit d75b34c)
2. Run full test suite locally: `cd backend && ./mvnw clean test` (requires Docker for Testcontainers Postgres)
3. Build JAR: `cd backend && ./mvnw clean package`
4. Deploy `backend/target/tpr-platform-0.1.0-SNAPSHOT.jar` to production
5. Run Flyway migrations on production DB (automatic on Spring Boot startup if `spring.flyway.enabled=true`)
6. Verify MCP server responding: `curl http://prod:8080/api/v1/items -H "Authorization: Bearer ..."`
7. Run final code review: `/superpowers:requesting-code-review` (optional, for whole-branch review)
8. Finish development branch: `/superpowers:finishing-a-development-branch`

---

## Important Files & Directories

Backend and frontend are strictly separated: each owns its folder, its build
tooling, and its Dockerfile. Neither build depends on the other.

```
├── backend/                       # Spring Boot 4.2.0 — MCP server + REST API + Skill Governance
│   ├── src/main/java/de/papplic/ccr/
│   │   ├── TprPlatformApplication.java
│   │   ├── config/  iam/  catalog/  resolution/  mcp/  portal/
│   │   ├── gateway/  evidence/  incidents/  metrics/  models/  analytics/  audit/
│   │   ├── org/  skillcatalog/  personalskill/  discover/  eval/  ruleproposal/  governance/  ai/
│   │   └── oauth2/  search/  telemetry/
│   ├── src/main/resources/
│   │   ├── application.yml
│   │   └── db/migration/{V1..V37,R}__*.sql (no V22, V26)
│   ├── src/test/java/de/papplic/ccr/
│   │   ├── BaseIntegrationTest.java
│   │   ├── TestSeeds.java
│   │   └── **/*Test.java
│   ├── pom.xml
│   ├── mvnw / mvnw.cmd / .mvn/
│   ├── Dockerfile                 # Multi-stage Maven build → non-root JRE runtime (app)
│   └── .dockerignore
├── frontend/                      # Nx 24 + Angular 22 — unified admin & skill hub portal
│   ├── apps/admin/                # Admin application (18 pages + proxy.conf.json)
│   │   └── src/environments/      # environment.ts | .docker.ts | .prod.ts
│   ├── libs/shared/               # auth / api (with SSE client) / types / ui
│   ├── e2e/                       # Playwright E2E test suite (skill-hub.spec.ts)
│   ├── package.json / playwright.config.ts
│   ├── nx.json / .nxignore / tsconfig.base.json
│   ├── Dockerfile                 # npm build → nginx runtime
│   ├── nginx.conf                 # SPA fallback + backend reverse proxy
│   └── .dockerignore
├── docs/
│   └── superpowers/               # Specs and implementation plans
├── docker-compose.yml             # pgvector:pg16 + backend + frontend
└── CLAUDE.md                      # This file
```

### Container Boundaries

| Service    | Build context | Port           | Runtime |
|------------|---------------|----------------|---------|
| `postgres` | image only    | 127.0.0.1:5432 (loopback only) | `pgvector/pgvector:pg16` |
| `backend`  | `./backend`   | 8080           | `eclipse-temurin:25-jre-alpine` (non-root user `app`) |
| `frontend` | `./frontend`  | 4200 → 80      | `nginx:1.28-alpine` (CSP on the SPA shell, see `nginx.conf`) |

nginx reverse-proxies `/api`, `/oauth2`, `/login`, and `/mcp` to `backend:8080`,
so the browser sees a single origin and no CORS setup is required.

The frontend image accepts `NG_CONFIGURATION` as a build arg: `docker` (default,
same-origin + demo login) or `production` (no seed tokens).

---

## Agents and skills

Claude Code loads these by itself; read the matching file before you start.

| File | Use for |
|---|---|
| [`audit-rls-enforcement`](.claude/skills/audit-rls-enforcement/SKILL.md) | Skill: Mandantentrennung (RLS) in company-mcp prüfen |
| [`rls-migration`](.claude/skills/rls-migration/SKILL.md) | Skill: Neue Tabelle oder Schemaänderung in company-mcp |
| [`rest-endpunkt`](.claude/skills/rest-endpunkt/SKILL.md) | Skill: REST-Endpunkt in company-mcp anlegen oder ändern |
| [`profile-queries`](.claude/skills/profile-queries/SKILL.md) | Skill: Langsame oder zu viele Datenbankabfragen in company-mcp finden |
| [`optimize-cache-strategy`](.claude/skills/optimize-cache-strategy/SKILL.md) | Skill: Zwischenspeicher in company-mcp prüfen oder ändern |
| [`analyze-test-coverage`](.claude/skills/analyze-test-coverage/SKILL.md) | Skill: Testlücken in company-mcp finden |
| [`optimize-build-time`](.claude/skills/optimize-build-time/SKILL.md) | Skill: Langsamen Build oder langsame CI in company-mcp untersuchen |
| [`governance-reviewer`](.claude/agents/governance-reviewer.md) | Agent: Prüft company-mcp-Änderungen an Skill-Freigabe, Modell-Gateway, Klassifikation, Budget und Audit auf offene statt geschlossene Fehlerfälle |

Further agents: [`.claude/agents/`](.claude/agents/README.md) (security, performance, tests, build).

---

## Contributing

### Before Opening a PR
1. Run full test suite locally and verify all pass
2. Follow TDD: write test first, implement, verify pass
3. Update this CLAUDE.md if behavior/architecture changes
4. Include commit message: `feat/fix/test: description`
5. Check Stage 1 design spec for constraints you might violate

### Review Criteria
- **Spec Compliance:** Does it match the design spec or a task brief?
- **Test Coverage:** Are new features/fixes tested? Do all tests pass?
- **Code Quality:** Is it clean, DRY, and well-structured? Are error cases handled?
- **No Regressions:** Does the full suite still pass?

---

## References

- **Design Spec:** `docs/superpowers/specs/2026-07-23-tpr-platform-stage1-design.md`
- **Implementation Plan:** `docs/superpowers/plans/2026-07-23-tpr-platform-stage1.md`
- **SDD Progress:** `.superpowers/sdd/progress.md`
- **Spring AI MCP Server:** https://github.com/spring-projects/spring-ai
- **Spring Boot 4.2.0:** https://spring.io/projects/spring-boot
- **PostgreSQL Row-Level Security:** https://www.postgresql.org/docs/current/ddl-rowsecurity.html
- **Java Virtual Threads (JEP 444):** https://docs.oracle.com/en/java/javase/21/core/virtual-threads.html

---

**Last Updated:** 2026-12-06  
**Author:** Claude Code (Subagent-Driven Development)  
**Status:** Stage 1 complete; Stage 2 in progress; hardening and feature rounds 2026-10-24/25 (see Recent Changes)

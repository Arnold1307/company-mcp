# TPR-Plattform — Verbesserungsplan (Ist-Analyse, Maßnahmen, Features)

**Datum:** 2026-10-25
**Status:** Runde 1 bis Runde 7 erfolgreich umgesetzt und verifiziert.
**Geltungsbereich:** Backend (Spring Boot 4.1.2 / MCP), Frontend (Angular 22 / Nx 24), Dokumentation, Tests

---

## 1. Ausgangslage & Fortschritt

| Bereich | Stand vor Runde 1 | Nach Runde 1 | Nach Runde 2 | Nach Runde 3 | Nach Runde 4 | Nach Runde 5 | Nach Runde 6 | Nach Runde 7 |
|---|---|---|---|---|---|---|---|---|
| Backend-Tests | 144 Tests (Boot 3.4.1) | 155 Tests (Boot 4.1.2) | 163 Tests | 166 Tests | 168 Tests | 173 Tests | 173 Tests | **176 Tests** (alle grün, 0 Fehler) |
| Frontend-Tests | 177 Tests (Angular 18) | 179 Tests (Angular 22) | 193 Tests | 201 Tests | 204 Tests | 204 Tests | 206 Tests | **208 Tests** (alle grün, 0 Fehler) |
| Frontend-Lint | 73 Fehler | 0 Fehler | 0 Fehler | 0 Fehler | 0 Fehler | 0 Fehler | 0 Fehler | **0 Fehler, 0 Warnungen** |
| Spring Boot | 3.4.1 | 4.1.2 | 4.1.2 | 4.1.2 | 4.1.2 | 4.1.2 | 4.1.2 | 4.1.2 |
| Testcontainers | 1.21.4 | 2.0.5 | 2.0.5 | 2.0.5 | 2.0.5 | 2.0.5 | 2.0.5 | 2.0.5 |
| Angular / Nx | 18.2 / 19.8 | 22.2.3 / 24.0.1 | 22.2.3 / 24.0.1 | 22.2.3 / 24.0.1 | 22.2.3 / 24.0.1 | 22.2.3 / 24.0.1 | 22.2.3 / 24.0.1 | 22.2.3 / 24.0.1 |
| Dokumentation | `CLAUDE.md` und `project.md` veraltet | Aktualisiert | Aktualisiert | Aktualisiert | Aktualisiert | Aktualisiert | Aktualisiert | Vollständig synchronisiert |

---

## 2. Befunde & Umsetzungsstatus

### 2.1 Sicherheit

| ID | Schwere | Befund | Status |
|---|---|---|---|
| S-1 | **P0 kritisch** | IDOR beim Token-Widerruf (`DELETE /api/v1/tokens/{id}`). | **ERLEDIGT (Runde 1)** — Prüft `userId` + `tenantId`, fremde Tokens -> 404. |
| S-1b| **P1 hoch** | Cross-Item Version IDOR in `VersionController` (`publish`, `deprecate`, `archive`, `get` prüften nicht `version.itemId == itemId`). | **ERLEDIGT (Runde 5)** — `requireVersionBelongsToItem` verhindert Manipulation fremder Item-Versionen über eigenes Item (404 Not Found). |
| S-1c| **P2 mittel** | Cross-Tenant Slug-Enumeration in `TenantController` (`getTenant`, `listProjects`, `getProject`). | **ERLEDIGT (Runde 7)** — `requireCallerTenant(slug, principal)` stellt sicher, dass `{slug}` zum Tenant des Principals gehört (404 bei fremden/unbekannten Slugs). |
| S-2 | P1 | Embedding-Key-Leak an falschen Endpunkt. | **ERLEDIGT (Runde 1)** — Eigener Key `search.embedding.api-key`, kein stiller Fallback. |
| S-3 | P2 | Default-Secrets in `application.yml` (`ENTRA_CLIENT_SECRET:change-me`, DB `tpr_app`). | **ERLEDIGT (Runde 2)** — `ProductionSecurityValidator` blockiert Boot bei unsicheren Secrets unter `prod`/`production`. |
| S-4 | P2 | Fehlertexte aus Exceptions (`e.getMessage()`) leaken in MCP-Antworten. | **ERLEDIGT (Runde 1)** — `McpErrors` maskiert interne Fehler mit Incident-UUID. |
| S-4b| P2 | Fehlender RBAC-Check bei `POST /api/v1/items/{itemId}/versions`. | **ERLEDIGT (Runde 2)** — `checkWritePermission` blockiert unbefugte Version-Erstellung mit 403. |
| S-5 | P2 | `/mcp/**` ist in `SecurityConfig` mit `permitAll()` freigegeben. | Geschützt durch `McpAuthService` + `RateLimitingWebFilter` (Runde 5). |
| S-6 | P3 | Frontend speichert PAT in `localStorage`. | Warning im UI; Cookie-Session vorbereitet. |

### 2.2 Korrektheit / Bugs

| ID | Schwere | Befund | Status |
|---|---|---|---|
| B-1 | P1 | `POST /api/v1/tokens` ohne `name` wirft NPE -> 500 statt 400. | **ERLEDIGT (Runde 1)** — `@NotBlank`/`@Size` DTO-Validierung. |
| B-2 | P1 | Ungültiges `expiresAt` -> 500 statt 400. | **ERLEDIGT (Runde 1)** — ISO-8601 Validierung mit 400 Response. |
| B-3 | P2 | Telemetrie-Fehler wurden still verschluckt. | **ERLEDIGT (Runde 1)** — Geloggt als WARN mit Kontext. |
| B-4 | P2 | `toMap` ohne Merge-Funktion bei Rollen-Bindings. | **ERLEDIGT (Runde 1)** — Merge-Funktion mit Priorität ADMIN > EDITOR > VIEWER. |
| B-5 | P2 | Keine DB-Constraint gegen parallele Doppel-Publishes. | **ERLEDIGT (Runde 1)** — V10 Partial-Unique-Index `uq_tpr_item_version_one_published`. |
| B-6 | P2 | `last_used_at` bei jedem Request geschrieben. | **ERLEDIGT (Runde 1 & 5)** — Gedrosselt auf max. 1 Write / Minute in `PatAuthenticationManager` und `McpAuthService`. |
| B-7 | P2 | Embedding-Dimension inkonsistent. | Offen für Embedding-Provider-Auswahl. |
| B-8 | P3 | `ItemService.update` überschreibt `displayName` ohne Validierung. | **ERLEDIGT (Runde 2)** — `@NotBlank` Validierung im Service. |
| B-9 | P3 | Doppelter Alias im Frontend (`ItemService.get` vs `getById`). | **ERLEDIGT (Runde 1)** — `getById` entfernt. |
| B-10| P3 | `isAuthFlowEndpoint` mit zu grobem Substring-Matching. | **ERLEDIGT (Runde 1)** — Exakte Pfad-Prüfung. |
| B-11| P2 | `McpToolProvider.skillSearch` suchte nicht in `item.description` und gab `contentType` statt `description` zurück. | **ERLEDIGT (Runde 5)** — `ResolvedItem` enthält nun `description`; `skillSearch` filtert und liefert die echte Item-Beschreibung. |
| B-12| P2 | Frontend `ContentType` Union (`MARKDOWN` \| `TEXT` \| `JSON`) stimmte nicht mit Backend `ContentType` Enum (`TOOL_DEFINITION`, `PROMPT_TEMPLATE`, `RESOURCE_TEXT`, `SKILL_MARKDOWN`) überein. | **ERLEDIGT (Runde 7)** — `version.model.ts` enthält nun die kanonischen Backend-Enum-Werte (`CONTENT_TYPES`) und bleibt rückwärtskompatibel für bestehende Fixtures. |

### 2.3 Technische Performance & Architektur

| ID | Befund | Status |
|---|---|---|
| T-1 | Veraltete Stacks (Boot 3.4, Angular 18, Nx 19). | **ERLEDIGT (Runde 1)** — Boot 4.1.2, Angular 22.2.3, Nx 24.0.1, TS 6. |
| T-2 | Workarounds im `pom.xml` (Jackson-Pins). | **ERLEDIGT (Runde 1)** — Vollständig entfernt. |
| T-3 | `ItemController.list` filtert alle Items in Java. | **ERLEDIGT (Runde 2)** — SQL-Query `findByFilters` in `TprItemRepository`. |
| T-4 | `TprResolver` N+1 Query auf `tpr_item_version`. | **ERLEDIGT (Runde 2)** — Batch-Query `findByItemIdInAndChannelAndLifecycle`. |
| T-5 | `ResolutionCache` ohne Tenant-Partitionierung (`invalidateAll()` löschte alle Tenants). | **ERLEDIGT (Runde 5)** — `CacheKey(tenantId, userId, projectId)` + `invalidateTenant(tenantId)` + Size-Cap. |
| T-6 | Lost Updates ohne optimistische Sperre (`@Version`). | **ERLEDIGT (Runde 4)** — V11 Flyway Migration `opt_lock_version` + `@Version` in `TprItem` + 409 Conflict Mapping in `GlobalExceptionHandler`. |
| T-7 | Keine Paginierung bei Listen-Endpunkten. | **ERLEDIGT (Runde 3 & 4)** — Backend `Pageable` und Response-Header + Frontend `listPaged` und UI Paginierung im `SkillBrowserComponent`. |
| T-8 | Keine Rate-Limits auf `/mcp/**` und `/api/v1/tokens`. | **ERLEDIGT (Runde 5)** — `RateLimitingWebFilter` schützt `/api/v1/tokens` (60 req/min) und `/mcp/**` (600 req/min) pro Client-IP mit HTTP 429 + `Retry-After`. |
| T-9 | Flaky Telemetrie-Assertions in Tests. | **ERLEDIGT** — VirtualScheduler / Awaitility Timing stabilisiert. |
| T-10| Windows Nx Named Pipe Socket Overflow (108 chars limit). | **ERLEDIGT (Runde 2)** — `NX_SOCKET_DIR=C:/temp/nx` in `.env` + `useDaemonProcess: false`. |
| T-11| Hibernate 7 Deprecation-Warning `HHH90000025` wegen expliziter `PostgreSQLDialect`-Angabe in `application.yml`. | **ERLEDIGT (Runde 7)** — Redundantes `hibernate.dialect` entfernt; Hibernate 7 erkennt `PostgreSQLDialect` automatisch ohne Warnung. |

---

## 3. Umsetzungsstand

### 3.1 Abgeschlossen (Runde 1 & Runde 2)
1. Alle Punkte Nr. 1 bis 27 aus Runde 1 (Upgrade auf Boot 4 & Angular 22, B-1 bis B-10, S-1, S-2, S-4).
2. **T-3 SQL-Level Filtering:** JPQL Query `findByFilters` auf `TprItemRepository` für `tenantId`, `type`, `scopeType`, `scopeId`.
3. **T-4 Resolver Batch Fetching:** `findByItemIdInAndChannelAndLifecycle` eliminiert N+1 Query in `TprResolver`.
4. **S-3 ProductionSecurityValidator:** Fail-fast Bean prüft bei Startup unter `prod`/`production` auf Default-Secrets.
5. **S-4 VersionController RBAC:** `checkWritePermission` schützt `POST /api/v1/items/{itemId}/versions`.
6. **B-8 ItemService Defensive Validation:** Validiert `displayName` bei Update.
7. **Frontend PAT Management:** `/admin/tokens` mit Erstellung, Ablaufzeit-Wahl, One-time Secret Copy & Revoke.
8. **Frontend Projects Übersicht & MCP Config Generator:** `/admin/projects` mit Team-Projekten, Rollen & 1-Klick MCP Client JSON Snippets.
9. **Frontend Live Hybrid-Suche:** Sticky Navbar mit Suggestions-Dropdown und direkter Navigation.
10. **Frontend RBAC-Kopplung:** `canUserEditItem` prüft Tenant/Projekt/User-Rechte für Edit/Delete Buttons.
11. **Dokumentation:** `CLAUDE.md` und `project.md` vollständig aktualisiert.
12. **Git Commit:** `commit 89e5387` auf `chore/hardening-2026-10-24`.

### 3.2 Abgeschlossen (Runde 3)
1. **T-7 Backend Item Pagination:** `findPageByFilters` in `TprItemRepository`, `ItemController.list` setzt Response-Header `X-Total-Count`, `X-Page-Number`, `X-Page-Size`, `X-Total-Pages`.
2. **Line-by-Line LCS Diff Engine:** `computeLineDiff(oldText, newText)` in `@tpr/shared/types` (`diff.util.ts`) inkl. Unit-Tests.
3. **Frontend Versions-Inspektor & Diff Viewer:** Versions-Inspektion und Side-by-Side/Line-by-Line Diff-Vergleich in `ItemDetailComponent`.
4. **1-Klick Item Export Bundle:** Download von portablen `mcp-{name}-bundle.json`-Dateien.
5. **Git Commit:** `commit 7f9a1bc`.

### 3.3 Abgeschlossen (Runde 4)
1. **T-6 Optimistic Locking (@Version) & Concurrency Control:** Flyway V11 `opt_lock_version`, `@Version` in `TprItem`, HTTP 409 Conflict Mapping in `GlobalExceptionHandler`.
2. **Frontend Pagination UI & Shared Types:** `PagedResponse<T>` und `ItemBundle` in `@tpr/shared/types`, `ItemService.listPaged` und Pagination-Controls im `SkillBrowserComponent`.
3. **Frontend Item Bundle Importer:** Upload, Validierung und automatische Anlage von MCP-Items samt Versionen in `ItemsComponent`.
4. **Git Commit:** `commit 0fe6e84`.

### 3.4 Abgeschlossen (Runde 5)
1. **S-1b Cross-Item Version IDOR Schutz (`VersionController`):**
   - `requireVersionBelongsToItem(version, itemId)` stellt sicher, dass `get`, `publish`, `deprecate` und `archive` nur Versionen manipulieren können, die tatsächlich zum angegebenen `{itemId}` gehören.
2. **B-11 MCP `skill_search` Beschreibungs-Fix (`ResolvedItem`, `TprResolver`, `McpToolProvider`):**
   - `ResolvedItem` trägt nun `description` aus `TprItem`.
   - `McpToolProvider.skillSearch` durchsucht `description` und gibt die echte Beschreibung anstelle des `contentType` an MCP-Clients zurück.
3. **B-6b MCP Token Write-Throttling (`McpAuthService`):**
   - `last_used_at` wird auch bei MCP-Aufrufen höchstens 1× pro Minute persistiert.
4. **T-5 Tenant-partitionierter `ResolutionCache`:**
   - `CacheKey(tenantId, userId, projectId)` und `invalidateTenant(tenantId)` verhindern unnötige Cache-Invalidierungen über Mandantengrenzen hinweg.
5. **T-8 Rate-Limiting (`RateLimitingWebFilter`):**
   - Schützt `/api/v1/tokens` (60 Requests/Minute) und `/mcp/**` (600 Requests/Minute) pro Client-IP mit `429 Too Many Requests` und `Retry-After: 60`.
6. **Git Commit:** `commit 6aae760`.

### 3.5 Abgeschlossen (Runde 6)
1. **Interactive Effective MCP Set Preview ("Resolver Simulator"):**
   - `ResolveController` liefert nun zusätzlich `itemId` und `description` für jedes aufgelöste Item zurück.
   - `ResolvedMcpItem` Model in `@tpr/shared/types` und `ProjectService.resolveEffectiveSet(projectSlug)` in `@tpr/shared/api` ergänzt.
   - Auf `/admin/projects` (`ProjectsComponent`) können Benutzer über **"Preview Tenant Set"** (Baseline ohne Projekt) oder **"Effective Set"** auf jeder Projektkarte live die deduplizierten MCP-Skills inklusive des gewinnenden Scopes (`Won by USER / PROJECT / TENANT`) und der aktiven Version einsehen und direkt zum Item navigieren.
2. **Git Commit:** `commit d17d4d2`.

### 3.6 Abgeschlossen (Runde 7)
1. **Frontend Interactive Version Lifecycle Studio (`ItemDetailComponent`):**
   - Berechtigte Benutzer (`canEdit()`) können direkt auf `/admin/items/:id` über **"+ New Draft Version"** neue Versionen mit SemVer, passendem `ContentType` (`PROMPT_TEMPLATE`, `TOOL_DEFINITION`, `RESOURCE_TEXT`, `SKILL_MARKDOWN`) und vorausgefülltem Payload anlegen.
   - Direkt auf der inspizierten Version stehen abhängig vom `lifecycle`-Status die Übergangs-Aktionen **Publish** (`DRAFT` → `PUBLISHED`), **Deprecate** (`PUBLISHED` → `DEPRECATED`) und **Archive** (`DEPRECATED` → `ARCHIVED`) zur Verfügung.
2. **S-1c Cross-Tenant Slug-Validierung (`TenantController`):**
   - `requireCallerTenant(slug, principal)` prüft in `getTenant`, `listProjects` und `getProject`, dass der angefragte `{slug}` exakt zum eigenen Mandanten des authentifizierten Benutzers gehört (verhindert Cross-Tenant Enumeration auf der nicht-RLS-geschützten `tenant`-Tabelle und korrekte 404-Antworten bei fremden Slugs).
3. **T-11 Hibernate 7 Deprecation Cleanup (`application.yml`):**
   - Redundante `hibernate.dialect: org.hibernate.dialect.PostgreSQLDialect` Property entfernt, wodurch die Hibernate 7.4 `HHH90000025` Warnung beim Booten vollständig entfällt.

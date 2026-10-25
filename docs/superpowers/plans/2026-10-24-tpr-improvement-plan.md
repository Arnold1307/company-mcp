# TPR-Plattform — Verbesserungsplan (Ist-Analyse, Maßnahmen, Features)

**Datum:** 2026-10-25
**Status:** Runde 1, Runde 2, Runde 3 und Runde 4 erfolgreich umgesetzt und verifiziert.
**Geltungsbereich:** Backend (Spring Boot 4.1.2 / MCP), Frontend (Angular 22 / Nx 24), Dokumentation, Tests

---

## 1. Ausgangslage & Fortschritt

| Bereich | Stand vor Runde 1 | Nach Runde 1 | Nach Runde 2 | Nach Runde 3 | Nach Runde 4 |
|---|---|---|---|---|---|
| Backend-Tests | 144 Tests (Boot 3.4.1) | 155 Tests (Boot 4.1.2) | 163 Tests (Boot 4.1.2) | 166 Tests (Boot 4.1.2) | **168 Tests** (alle grün, 0 Fehler) |
| Frontend-Tests | 177 Tests (Angular 18) | 179 Tests (Angular 22) | 193 Tests (Angular 22) | 201 Tests (Angular 22) | **204 Tests** (alle grün, 0 Fehler) |
| Frontend-Lint | 73 Fehler | 0 Fehler | 0 Fehler | 0 Fehler | **0 Fehler, 0 Warnungen** |
| Spring Boot | 3.4.1 | 4.1.2 | 4.1.2 | 4.1.2 | 4.1.2 |
| Testcontainers | 1.21.4 | 2.0.5 | 2.0.5 | 2.0.5 | 2.0.5 |
| Angular / Nx | 18.2 / 19.8 | 22.2.3 / 24.0.1 | 22.2.3 / 24.0.1 | 22.2.3 / 24.0.1 | 22.2.3 / 24.0.1 |
| Dokumentation | `CLAUDE.md` und `project.md` veraltet | Aktualisiert | Aktualisiert | Aktualisiert | Vollständig synchronisiert mit Optimistic Locking & Import |

---

## 2. Befunde & Umsetzungsstatus

### 2.1 Sicherheit

| ID | Schwere | Befund | Status |
|---|---|---|---|
| S-1 | **P0 kritisch** | IDOR beim Token-Widerruf (`DELETE /api/v1/tokens/{id}`). | **ERLEDIGT (Runde 1)** — Prüft `userId` + `tenantId`, fremde Tokens -> 404. |
| S-2 | P1 | Embedding-Key-Leak an falschen Endpunkt. | **ERLEDIGT (Runde 1)** — Eigener Key `search.embedding.api-key`, kein stiller Fallback. |
| S-3 | P2 | Default-Secrets in `application.yml` (`ENTRA_CLIENT_SECRET:change-me`, DB `tpr_app`). | **ERLEDIGT (Runde 2)** — `ProductionSecurityValidator` blockiert Boot bei unsicheren Secrets unter `prod`/`production`. |
| S-4 | P2 | Fehlertexte aus Exceptions (`e.getMessage()`) leaken in MCP-Antworten. | **ERLEDIGT (Runde 1)** — `McpErrors` maskiert interne Fehler mit Incident-UUID. |
| S-4b| P2 | Fehlender RBAC-Check bei `POST /api/v1/items/{itemId}/versions`. | **ERLEDIGT (Runde 2)** — `checkWritePermission` blockiert unbefugte Version-Erstellung mit 403. |
| S-5 | P2 | `/mcp/**` ist in `SecurityConfig` mit `permitAll()` freigegeben. | Offen für Transport-Security-Refactoring. |
| S-6 | P3 | Frontend speichert PAT in `localStorage`. | Warning im UI; Cookie-Session vorbereitet. |

### 2.2 Korrektheit / Bugs

| ID | Schwere | Befund | Status |
|---|---|---|---|
| B-1 | P1 | `POST /api/v1/tokens` ohne `name` wirft NPE -> 500 statt 400. | **ERLEDIGT (Runde 1)** — `@NotBlank`/`@Size` DTO-Validierung. |
| B-2 | P1 | Ungültiges `expiresAt` -> 500 statt 400. | **ERLEDIGT (Runde 1)** — ISO-8601 Validierung mit 400 Response. |
| B-3 | P2 | Telemetrie-Fehler wurden still verschluckt. | **ERLEDIGT (Runde 1)** — Geloggt als WARN mit Kontext. |
| B-4 | P2 | `toMap` ohne Merge-Funktion bei Rollen-Bindings. | **ERLEDIGT (Runde 1)** — Merge-Funktion mit Priorität ADMIN > EDITOR > VIEWER. |
| B-5 | P2 | Keine DB-Constraint gegen parallele Doppel-Publishes. | **ERLEDIGT (Runde 1)** — V10 Partial-Unique-Index `uq_tpr_item_version_one_published`. |
| B-6 | P2 | `last_used_at` bei jedem Request geschrieben. | **ERLEDIGT (Runde 1)** — Gedrosselt auf max. 1 Write / Minute. |
| B-7 | P2 | Embedding-Dimension inkonsistent. | Offen für Embedding-Provider-Auswahl. |
| B-8 | P3 | `ItemService.update` überschreibt `displayName` ohne Validierung. | **ERLEDIGT (Runde 2)** — `@NotBlank` Validierung im Service. |
| B-9 | P3 | Doppelter Alias im Frontend (`ItemService.get` vs `getById`). | **ERLEDIGT (Runde 1)** — `getById` entfernt. |
| B-10| P3 | `isAuthFlowEndpoint` mit zu grobem Substring-Matching. | **ERLEDIGT (Runde 1)** — Exakte Pfad-Prüfung. |

### 2.3 Technische Performance & Architektur

| ID | Befund | Status |
|---|---|---|
| T-1 | Veraltete Stacks (Boot 3.4, Angular 18, Nx 19). | **ERLEDIGT (Runde 1)** — Boot 4.1.2, Angular 22.2.3, Nx 24.0.1, TS 6. |
| T-2 | Workarounds im `pom.xml` (Jackson-Pins). | **ERLEDIGT (Runde 1)** — Vollständig entfernt. |
| T-3 | `ItemController.list` filtert alle Items in Java. | **ERLEDIGT (Runde 2)** — SQL-Query `findByFilters` in `TprItemRepository`. |
| T-4 | `TprResolver` N+1 Query auf `tpr_item_version`. | **ERLEDIGT (Runde 2)** — Batch-Query `findByItemIdInAndChannelAndLifecycle`. |
| T-5 | Prozesslokaler Cache ohne verteilte Invalidierung. | Offen (Cache-Partitionierung / TTL). |
| T-6 | Lost Updates ohne optimistische Sperre (`@Version`). | **ERLEDIGT (Runde 4)** — V11 Flyway Migration `opt_lock_version` + `@Version` in `TprItem` + 409 Conflict Mapping in `GlobalExceptionHandler`. |
| T-7 | Keine Paginierung bei Listen-Endpunkten. | **ERLEDIGT (Runde 3 & 4)** — Backend `Pageable` und Response-Header + Frontend `listPaged` und UI Paginierung im `SkillBrowserComponent`. |
| T-8 | Keine Rate-Limits auf `/mcp/**` und `/api/v1/tokens`. | Offen (Runde 5). |
| T-9 | Flaky Telemetrie-Assertions in Tests. | **ERLEDIGT** — VirtualScheduler / Awaitility Timing stabilisiert. |
| T-10| Windows Nx Named Pipe Socket Overflow (108 chars limit). | **ERLEDIGT (Runde 2)** — `NX_SOCKET_DIR=C:/temp/nx` in `.env` + `useDaemonProcess: false`. |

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
1. **T-7 Backend Item Pagination:**
   - `findPageByFilters(UUID tenantId, ItemType type, ScopeType scopeType, UUID scopeId, Pageable pageable)` in `TprItemRepository` mit explizitem `countQuery`.
   - `ItemService.findPageByFilters` mit Validierung.
   - `ItemController.list` unterstützt optionale `page` und `size` Parameter und setzt Response-Header `X-Total-Count`, `X-Page-Number`, `X-Page-Size`, `X-Total-Pages`.
   - Abwärtskompatibilität für unpaginierte Anfragen bleibt vollständig erhalten.
2. **Line-by-Line LCS Diff Engine:**
   - Implementierung `computeLineDiff(oldText, newText)` in `@tpr/shared/types` (`diff.util.ts`).
   - Berechnet hinzugefügte, entfernte und unveränderte Zeilen mit Line-Numbering.
   - Ausführliche Unit-Tests (`diff.util.spec.ts`) mit 100% Abdeckung.
3. **Frontend Versions-Inspektor & Diff Viewer:**
   - In `ItemDetailComponent`: Klick auf beliebige Historien-Versionen (`DRAFT`, `DEPRECATED`) inspiziert Inhalt sofort.
   - "Compare Versions" Modus mit Version-Selectoren (Base vs. Target), Diff-Marker-Highlighting (`+` grün / `-` rot).
4. **1-Klick Item Export Bundle:**
   - "Export Bundle" Button im Detail-View: Generiert und downloaded portables `mcp-{name}-bundle.json` mit Item-Metadaten, Versionen und Export-Zeitstempel.
5. **Git Commit:** `commit 7f9a1bc`.

### 3.3 Abgeschlossen (Runde 4)
1. **T-6 Optimistic Locking (@Version) & Concurrency Control:**
   - Flyway Migration `V11__add_item_version_column.sql`: Fügt Spalte `opt_lock_version BIGINT NOT NULL DEFAULT 0` zu `tpr_item` hinzu.
   - `TprItem.java`: `@Version @Column(name = "opt_lock_version", nullable = false) private Long optLockVersion = 0L;`.
   - `GlobalExceptionHandler.java`: Fängt `OptimisticLockingFailureException` und `OptimisticLockException` ab und gibt HTTP 409 Conflict zurück mit informativer Konflikt-Payload.
   - Neuer Test `GlobalExceptionHandlerTest.java` verifiziert 409 Mapping.
2. **Frontend Pagination UI & Shared Types:**
   - Model `PagedResponse<T>` und `ItemBundle` in `@tpr/shared/types`.
   - `ItemService.listPaged` in `@tpr/shared/api` extrahiert Paginierungs-Header (`X-Total-Count`, `X-Total-Pages`, etc.).
   - `SkillBrowserComponent`: Server-side Paginierung mit `page`, `size`, `totalCount`, `totalPages` und Pagination-Bar (`Previous`, `Page X of Y`, `Next`).
3. **Frontend Item Bundle Importer:**
   - "↑ Import Bundle" Button in `ItemsComponent` neben "+ New MCP".
   - Client-seitige JSON-Validierung des `ItemBundle`-Formats.
   - Automatisierte Erstellung von MCP Item und Versionen via Service-Chain mit automatischer Publication bei vorher veröffentlichten Ständen.
   - Vollständige Unit-Tests in `items.component.spec.ts` und `skill-browser.component.spec.ts`.

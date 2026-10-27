# TPR-Plattform — Nächste Schritte (Bestandsaufnahme + Roadmap)

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Die Plattform vom Feature-Prototyp zu einem Produkt machen, das ein Team ohne SQL-Zugriff einrichten, betreiben und sicher weiterentwickeln kann.

**Architecture:** Vier Phasen. Phase 0 räumt Doku, Plan-Altlasten und CI auf. Phase 1 schließt die Lücke „Onboarding nur per SQL“ (Admin-API und UI für Projekte, Benutzer, Rollen). Phase 2 macht den Item-Workflow vollständig (Draft bearbeiten/verwerfen, Rollback, Freigabe, Audit-Log). Phase 3 betrifft Betrieb und Skalierung. Phase 0 und 1 sind hier task-genau beschrieben. Für Phase 2 und 3 gibt es Arbeitspakete mit Akzeptanzkriterien, aus denen jeweils ein eigener Detailplan entsteht.

**Tech Stack:** Java 21 · Spring Boot 4.1.2 · Spring AI 2.0.2 MCP · PostgreSQL 16 + RLS · Flyway · Angular 22 · Nx 24 · Jest · Testcontainers

**Spec:** `docs/superpowers/specs/2026-07-23-tpr-platform-stage1-design.md`, `docs/superpowers/plans/2026-10-24-tpr-improvement-plan.md`, `TODO.md`

**Methodik:** Die Bestandsaufnahme beruht auf Code-Lektüre vom 2026-10-27, also auf Controllern, Services, Routen, Komponenten und Testdateien. Die App wurde dafür nicht durchgeklickt, und die Tests wurden nicht neu ausgeführt. Als Test-Baseline gilt die aus `CLAUDE.md`: Backend 166, Frontend 201 grün.

---

## Teil A — Bestandsaufnahme

### A.1 Backend: was da ist, was fehlt

**Vorhanden und solide:** RLS-Mandantentrennung, PAT und OAuth2, RBAC pro Projekt (`RBACAuthorizer.requireEditor` prüft `principal.projectRoles()`), Version-Lifecycle mit DB-Garantie „ein PUBLISHED pro Channel“, Optimistic Locking, Rate-Limiting, hybride Suche, MCP-Meta-Tools `skill_search`/`load_skill` sowie Prompt- und Resource-Adapter, Analytics.

**Lücken (nach Gewicht sortiert):**

| # | Lücke | Folge |
|---|---|---|
| B1 | **Keine Verwaltungs-API für Projekte, Benutzer und Rollen.** `TenantController` ist rein lesend, für `RoleBinding` gibt es keinen Endpoint. | Ein neues Team oder Projekt lässt sich nur per SQL oder Flyway-Seed anlegen. Das ist der größte Produkt-Blocker. |
| B2 | **Drafts sind nicht bearbeitbar oder löschbar.** `VersionService` kennt nur `create/publish/deprecate/archive`. | Ein Tippfehler im Draft erzwingt eine neue Versionsnummer. Verworfene Drafts bleiben für immer liegen. |
| B3 | **Kein Rollback.** Eine DEPRECATED-Version lässt sich nicht wieder veröffentlichen. | Nach einem fehlerhaften Publish muss man die alte Version manuell kopieren und neu anlegen. |
| B4 | **Kein Audit-Log.** Es wird nirgends festgehalten, wer wann was veröffentlicht, gelöscht oder welche Rolle vergeben hat. | Für den Einsatz im Unternehmen (Governance, Revision) reicht `tpr_usage` (Telemetrie) nicht aus. |
| B5 | **Bundle-Export/-Import läuft nur im Client.** Der Import im Frontend schickt N einzelne POSTs. | Nicht transaktional: Bricht der Import mittendrin ab, bleibt ein halbes Bundle zurück. |
| B6 | **Controller liefern `Map<String,Object>`** statt typisierter Response-DTOs. | Das OpenAPI-Schema ist dadurch wertlos, und das Frontend-Modell driftet (Bug B-12 war genau so eine Drift). |
| B7 | **Kein Freigabe-Workflow (Vier-Augen-Prinzip)** vor einem Publish auf einen TENANT-Scope. | Ein einzelner Admin kann unbemerkt etwas an alle Nutzer ausrollen. |
| B8 | **Die Channel-Semantik `BETA` ist unklar.** Laut Enum gibt es `STABLE, BETA`. Noch zu prüfen: Wer bekommt BETA, und lässt sich das im UI wählen? | Ein toter Enum-Wert oder ein verstecktes Feature. |
| B9 | **Rate-Limit und `ResolutionCache` liegen im Speicher** (`ConcurrentHashMap`). | Bei mehreren Instanzen gilt das Limit pro Pod, und die Cache-Invalidierung nach einem Publish greift nur lokal (bis zu 5 Minuten veraltete Sets). |
| B10 | **Die Embedding-Dimension ist offen** (B-7 im Improvement-Plan). | Die Vektorsuche ist praktisch inaktiv. |
| B11 | **Die Punkte aus `TODO.md` fehlen:** Kosten pro Lauf, Modell-Register, Regressionsläufe. | Die Anforderungen aus der Projektübersicht, Kapitel 9, sind offen. |

### A.2 Frontend: gut genug? verständlich?

**Gut:** saubere Lib-Struktur (`shared/{api,auth,types,ui}`), Lazy Routes, Signals, rollenabhängiges `canEdit` pro Projekt, Diff-Viewer, ein `mcpServers`-Snippet per Klick und 31 Spec-Dateien.

**Probleme:**

| # | Problem | Verbesserung |
|---|---|---|
| F1 | **Es fehlt ein roter Faden für Neue.** Begriffe wie Item, Version, Channel, Scope, Subscription und Opt-in werden nirgends erklärt. Der Weg „Ich will das in Claude Code nutzen“ ist über die Seiten Projects und Tokens verteilt. | Einen **Getting-Started-Assistenten** auf dem Dashboard bauen: Token erzeugen → Projekt wählen → Snippet kopieren → `skill_search` testen. Dazu Glossar-Tooltips an den Fachbegriffen. |
| F2 | **`/admin/settings` ist ein Platzhalter**, obwohl der Menüpunkt sichtbar ist. | Entweder befüllen (Profil, Rollen, Theme) oder ausblenden, bis Inhalt da ist. |
| F3 | **Es gibt keine Admin-Oberfläche für Projekte, Benutzer und Rollen** (hängt an B1). | Projekte anlegen, Mitglieder einladen und Rollen setzen über die Seite `/admin/members`. |
| F4 | **`item-detail` ist zu groß** (421 Zeilen TS, 423 Zeilen HTML). Item, Versionen, Studio, Diff und Subscription stecken in einer Komponente. | In `version-list`, `version-studio`, `version-diff` und `item-header` aufteilen. Das ist leichter zu testen und zu verstehen. |
| F5 | **`items.component.ts` hat ein Inline-Template mit 283 Zeilen.** Die Typ- und Scope-Filter stehen doppelt, in der Sidebar und auf der Seite. | Das Template auslagern und die Filter nur an einer Stelle anbieten. |
| F6 | **Die Typen werden von Hand gepflegt** (`libs/shared/types`). | Aus OpenAPI generieren (nach B6) und eine Drift-Prüfung in CI aufnehmen. |
| F7 | **UI-Sprache Englisch, Team und Doku Deutsch.** | Entscheidung nötig (siehe offene Fragen). |

### A.3 Workflow (Item-Lebenszyklus)

Heute läuft er so: Item anlegen → Version als DRAFT anlegen → **sofort** veröffentlichen → Nutzer bekommen die Version beim nächsten Cache-Miss (bis zu 5 Minuten).

Was fehlt:
1. **Vor dem Publish ausprobieren:** „Wie sähe mein effektives Set aus, wenn dieser Draft veröffentlicht wäre?“ (Die Set-Vorschau gibt es schon, aber nur für den Ist-Stand.)
2. **Draft korrigieren oder verwerfen** (B2).
3. **Freigabe** bei TENANT-weiten Änderungen (B7).
4. **Rollback mit einem Klick** (B3).
5. **Nachvollziehbarkeit** über das Audit-Log (B4).
6. **Benachrichtigung** der Subscriber, wenn ihre Version DEPRECATED wird.

### A.4 Tests

| # | Lücke |
|---|---|
| T1 | **Keine CI.** Es gibt kein `.github/workflows`. Die Grünmeldung hängt daran, dass jemand lokal testet. |
| T2 | **Keine E2E-Tests** (kein Playwright oder Cypress). Login, Item anlegen, Publish und MCP-Abruf sind nirgends durchgängig getestet. |
| T3 | **Kein Vertragstest zwischen Frontend und Backend** (siehe F6 und B6). |
| T4 | **RLS-Negativtests mit zweitem Mandanten:** Die Seed-Daten haben nur den Mandanten `papplic`. Ein Test mit einem zweiten Mandanten, der versucht, `papplic`-Daten über alle Endpoints zu lesen, fehlt als systematische Matrix. |
| T5 | **MCP-Ende-zu-Ende über Streamable HTTP mit Prompts und Resources** (`prompts/list`, `resources/read`) ist nur auf Adapter-Ebene getestet. |

### A.5 Doku-Hygiene

- `docs/superpowers/plans/2026-07-27-tpr-stage-a-bugfixes.md` (nicht eingecheckt) nennt noch Spring Boot 3.4.1. Task 3 daraus (projekt-spezifisches `requireEditor`) ist bereits im Code. Status klären, dann archivieren oder löschen.
- In `CLAUDE.md` stehen die Migrationen in der falschen Reihenfolge (V8, V9, V10, V6, V11, V7).
- `project.md` und `CLAUDE.md` wiederholen sich weitgehend. Ein Dokument sollte führend sein.
- Acht Pläne liegen nebeneinander, ohne Status-Index.

---

## Global Constraints

- Keine Versions-Upgrades in diesem Plan: Spring Boot 4.1.2, Angular 22, Java 21.
- Jede neue Tabelle bekommt `tenant_id` sowie RLS-Policies mit `ENABLE` und `FORCE` nach dem Muster aus V1/V3 (`NULLIF(current_setting('app.current_tenant_id', true), '')::uuid`).
- Neue Migrationen beginnen bei `V12__`.
- Backend-Tests erben von `BaseIntegrationTest` (Testcontainers, Rolle `tpr_app`). Ausführen mit `cd backend && ./mvnw test -Dtest=<Klasse>`.
- Frontend-Tests ausführen mit `cd frontend && npx nx run-many --target=test --all`.
- Blockierende JPA-Aufrufe in Controllern über `Mono.fromCallable(...).subscribeOn(virtualScheduler)`.
- Commits: `feat:`/`fix:`/`test:`/`docs:`/`ci:` plus `Co-Authored-By`-Zeile.

## Review Focus

1. **Zugriff auf einen fremden Mandanten über die neue Admin-API:** Admin von Mandant A setzt eine Rolle für einen Benutzer oder ein Projekt aus Mandant B. Erwartet wird **404**, nicht 403, damit kein Existenz-Orakel entsteht. Der Test gehört zu Task 1.3.
2. **Ein Admin entzieht sich selbst die letzte ADMIN-Rolle des Mandanten:** Der Mandant hätte danach keinen Admin mehr. Erwartet wird **409**. Der Test gehört zu Task 1.3.
3. **Rolle per PUT doppelt vergeben:** Es darf keine Duplikatzeile entstehen. Der Aufruf ist idempotent und liefert 200. Der Test gehört zu Task 1.3.
4. **Projekt-Slug existiert schon oder ist ungültig** (Großbuchstaben, Leerzeichen): Erwartet wird 409 bzw. 400 mit Feldfehler. Der Test gehört zu Task 1.2.
5. **Nach einer Rollenänderung gilt der Cache-Inhalt weiter:** Der Benutzer sieht bis zu 5 Minuten altes RBAC bzw. ein veraltetes effektives Set. Erwartet wird, dass `ResolutionCache` für den Benutzer invalidiert wird. Der Test gehört zu Task 1.3.

---

## Phase 0 — Aufräumen und Absichern (klein, sofort)

### Task 0.1: Doku-Altlasten bereinigen

**Files:**
- Modify: `CLAUDE.md` (Migrationsliste nach V-Nummer sortieren)
- Delete or move: `docs/superpowers/plans/2026-07-27-tpr-stage-a-bugfixes.md`, nach `docs/superpowers/plans/archive/`, sobald geprüft ist, dass Task 1, 2 und 4 erledigt sind
- Create: `docs/superpowers/plans/README.md` (eine Zeile pro Plan: Datum, Thema, Status `done|active|superseded`)

- [ ] **Step 1:** Für jeden Task im Stage-A-Plan prüfen, ob er erledigt ist. Task 1: `grep -n "TEXT_EVENT_STREAM" backend/src/test/java/de/papplic/ccr/mcp/McpIntegrationTest.java`. Task 4: Prüfung auf eine ungültige `type`/`scope`-Fehlerantwort in `ItemController`. Offene Tasks als Zeilen in diesen Plan übernehmen.
- [ ] **Step 2:** Den Index `plans/README.md` schreiben und die Migrationen in `CLAUDE.md` sortieren.
- [ ] **Step 3:** Committen: `docs: add plans index, archive stage-a plan, fix migration order`.

### Task 0.2: CI-Pipeline (GitHub Actions)

**Files:**
- Create: `.github/workflows/ci.yml`

Zwei Jobs, ausgelöst bei `push` und `pull_request` auf `main`:
- `backend`: `actions/setup-java@v4` (temurin 21, Maven-Cache), `cd backend && ./mvnw -B verify`. Docker ist auf `ubuntu-latest` vorhanden, Testcontainers läuft also.
- `frontend`: `actions/setup-node@v4` (Node 24, npm-Cache), `cd frontend && npm ci && npx nx run-many --target=test --all && npx nx run-many --target=lint --all && npx nx build admin`.
- `concurrency: { group: ci-${{ github.ref }}, cancel-in-progress: true }`, um Actions-Minuten zu sparen.

- [ ] **Step 1:** Workflow schreiben und lokal mit `act` oder per Push auf einen Feature-Branch prüfen. Erwartet: beide Jobs grün und Testanzahl ≥ 166/201.
- [ ] **Step 2:** Committen: `ci: add backend and frontend pipeline`.

### Task 0.3: Settings-Platzhalter entfernen oder befüllen

**Files:**
- Modify: `frontend/apps/admin/src/app/app.routes.ts`, `frontend/apps/admin/src/app/layouts/sidebar/sidebar.component.ts`

- [ ] **Step 1:** Test in `sidebar.component.spec.ts`: `it('does not show a Settings entry')` prüft, dass `navItems` keinen Eintrag mit `path` `settings` enthält.
- [ ] **Step 2:** Den Test laufen lassen und das FAIL bestätigen. Dann Route und Nav-Eintrag entfernen und das PASS bestätigen.
- [ ] **Step 3:** Committen: `fix(ui): hide unfinished settings page`.

---

## Phase 1 — Selbstverwaltung: Projekte, Mitglieder, Rollen

Damit fällt B1 und F3 weg. Ab dann braucht man kein SQL mehr für das Onboarding.

### Task 1.1: Typisierte Response-DTOs für die IAM-Endpoints

**Files:**
- Create: `backend/src/main/java/de/papplic/ccr/portal/dto/ProjectResponse.java`, `MemberResponse.java`
- Test: `backend/src/test/java/de/papplic/ccr/portal/AdminApiIntegrationTest.java` (neu, wird in 1.2 und 1.3 erweitert)

**Interfaces:**
- Produces: `record ProjectResponse(UUID id, String slug, String name, Instant createdAt)`
- Produces: `record MemberResponse(UUID userId, String username, String email, String scopeType, UUID scopeId, String role)`

- [ ] **Step 1:** Die DTOs anlegen. `TenantController.listProjects`/`getProject` geben `ProjectResponse` zurück statt einer Map. Die JSON-Feldnamen bleiben unverändert, die bestehenden `RestApiIntegrationTest`s müssen also grün bleiben.
- [ ] **Step 2:** `./mvnw test -Dtest=RestApiIntegrationTest` → PASS.
- [ ] **Step 3:** Committen: `refactor(portal): typed project response`.

### Task 1.2: Projekte anlegen, umbenennen, löschen (nur ADMIN)

**Files:**
- Create: `backend/src/main/java/de/papplic/ccr/iam/ProjectService.java`
- Create: `backend/src/main/java/de/papplic/ccr/portal/dto/CreateProjectRequest.java`
- Modify: `backend/src/main/java/de/papplic/ccr/portal/TenantController.java`
- Test: `AdminApiIntegrationTest`

**Interfaces:**
- Produces: `POST /api/v1/tenants/{slug}/projects`, Body `{slug, name}`, Antwort 201 mit `ProjectResponse`
- Produces: `PUT /api/v1/tenants/{slug}/projects/{projectSlug}`, Body `{name}`, Antwort 200
- Produces: `DELETE /api/v1/tenants/{slug}/projects/{projectSlug}`. Antwort 204. Bei vorhandenen PROJECT-Items 409.
- Produces: `ProjectService.create(UUID tenantId, String slug, String name): Project`, `rename(...)`, `delete(...)`
- `CreateProjectRequest`: `@Pattern(regexp = "^[a-z0-9][a-z0-9-]{1,62}$") slug`, `@NotBlank @Size(max=255) name`

- [ ] **Step 1: Tests schreiben**
  - `createProject_asAdmin_returns201` (alice, slug `new-proj`, danach liefert `GET .../projects/new-proj` 200)
  - `createProject_asEditor_returns403` (bob)
  - `createProject_duplicateSlug_returns409` (slug `demo-shop`)
  - `createProject_invalidSlug_returns400` (slug `Bad Slug`, Fehlerfeld `slug`)
  - `createProject_foreignTenantSlug_returns404` (Pfad `/tenants/other/projects`)
  - `deleteProject_withItems_returns409` (`demo-shop`)
- [ ] **Step 2:** `./mvnw test -Dtest=AdminApiIntegrationTest` → FAIL (405/404).
- [ ] **Step 3:** Implementieren. Den Mandanten über das vorhandene `requireCallerTenant` prüfen und `rbacAuthorizer.requireAdmin` nutzen. Duplikate erkennt `DataIntegrityViolationException`, die `GlobalExceptionHandler` auf 409 abbildet (nachsehen, ob es das Mapping schon gibt, sonst ergänzen).
- [ ] **Step 4:** Test → PASS. Vollständige Suite → keine Regression.
- [ ] **Step 5:** Committen: `feat(iam): project create/rename/delete API`.

### Task 1.3: Mitglieder und Rollen verwalten

**Files:**
- Create: `backend/src/main/java/de/papplic/ccr/iam/MembershipService.java`
- Create: `backend/src/main/java/de/papplic/ccr/portal/MemberController.java`
- Create: `backend/src/main/java/de/papplic/ccr/portal/dto/SetRoleRequest.java`
- Modify: `backend/src/main/java/de/papplic/ccr/resolution/ResolutionCache.java` (neu: `invalidateUser(UUID tenantId, UUID userId)`, falls es das noch nicht gibt)
- Test: `AdminApiIntegrationTest`, `ResolutionCacheTest`

**Interfaces:**
- Produces: `GET /api/v1/members` → `List<MemberResponse>` aller Bindings im Mandanten (ADMIN)
- Produces: `GET /api/v1/users?q=` → Suche nach Benutzern im Mandanten, für das Einladen (ADMIN)
- Produces: `PUT /api/v1/members/{userId}/roles`, Body `{scopeType: TENANT|PROJECT, scopeId, role: ADMIN|EDITOR|VIEWER}` → 200 und idempotent
- Produces: `DELETE /api/v1/members/{userId}/roles?scopeType=&scopeId=` → 204
- Produces: `MembershipService.setRole(UUID tenantId, UUID userId, ScopeType, UUID scopeId, Role): RoleBinding` und `removeRole(...)`
- Regel: Wenn auf TENANT-Ebene danach kein ADMIN mehr übrig wäre, wird `IllegalStateException` geworfen und auf 409 abgebildet.
- Hinweis: PAT-Principals laden `projectRoles` bei der Authentifizierung. Prüfen, ob `PatAuthenticationManager` das pro Request tut. Wenn ja, wirkt eine Änderung sofort, sonst muss hier ein Invalidierungshaken her.

- [ ] **Step 1: Tests schreiben**
  - `setRole_asAdmin_grantsEditor_thenCarolCanCreateProjectItem` (PUT carol EDITOR auf demo-shop, danach bekommt carol mit `ccr_cccc…` auf `POST /items` 201)
  - `setRole_twice_isIdempotent` (zweimal PUT, danach liefert `GET /members` genau eine Zeile für carol/demo-shop)
  - `setRole_asEditor_returns403` (bob)
  - `setRole_userOfOtherTenant_returns404` (zufällige UUID)
  - `removeLastTenantAdmin_returns409` (DELETE alice TENANT ADMIN)
  - `removeRole_revokesAccess` (bob EDITOR auf demo-shop entziehen, danach bekommt bob auf `POST /items` 403)
  - `ResolutionCacheTest.invalidateUser_dropsOnlyThatUsersEntries`
- [ ] **Step 2:** Tests → FAIL.
- [ ] **Step 3:** Implementieren. Nach `setRole`/`removeRole` `resolutionCache.invalidateUser(...)` aufrufen.
- [ ] **Step 4:** Tests → PASS. Vollständige Suite grün.
- [ ] **Step 5:** Committen: `feat(iam): member and role management API`.

### Task 1.4: Frontend — Seite „Members & Projects“

**Files:**
- Create: `frontend/libs/shared/api/src/lib/services/member.service.ts`
- Create: `frontend/libs/shared/types/src/lib/models/member.model.ts`
- Modify: `frontend/libs/shared/api/src/lib/services/project.service.ts` (`create`, `rename`, `delete`)
- Create: `frontend/apps/admin/src/app/pages/members/members.component.{ts,html,spec.ts}`
- Modify: `frontend/apps/admin/src/app/pages/projects/projects.component.{ts,html}` (Button „Neues Projekt“, nur für ADMIN)
- Modify: `app.routes.ts`, `sidebar.component.ts` (der Eintrag „Members“ ist nur für ADMIN sichtbar)

**Interfaces:**
- Consumes: Endpoints aus 1.2/1.3
- Produces: `MemberService.list(): Observable<Member[]>`, `setRole(userId, req): Observable<Member>`, `removeRole(userId, scopeType, scopeId): Observable<void>`, `searchUsers(q): Observable<UserSummary[]>`

- [ ] **Step 1: Specs schreiben**
  - `members.component.spec.ts`: Die Liste zeigt eine Zeile pro Binding. Die Rollenauswahl ruft `setRole` mit `{scopeType:'PROJECT', scopeId, role:'EDITOR'}` auf. Bei 409 erscheint die Meldung „Mindestens ein Tenant-Admin muss bleiben.“
  - `sidebar.component.spec.ts`: Der Eintrag „Members“ erscheint nur, wenn `currentUser().role === 'ADMIN'`.
  - `projects.component.spec.ts`: Der Button „Neues Projekt“ ist für EDITOR unsichtbar. Beim Anlegen wird `create` aufgerufen, und die Liste lädt neu.
- [ ] **Step 2:** `npx nx test admin` → FAIL.
- [ ] **Step 3:** Implementieren.
- [ ] **Step 4:** `npx nx run-many --target=test --all` → PASS.
- [ ] **Step 5:** Committen: `feat(ui): members and project management`.

### Task 1.5: Getting-Started-Assistent auf dem Dashboard

**Files:**
- Create: `frontend/apps/admin/src/app/components/getting-started/getting-started.component.{ts,html,spec.ts}`
- Modify: `frontend/apps/admin/src/app/pages/dashboard/dashboard.component.html`

Drei Schritte mit Status-Haken: (1) Token vorhanden? (`TokenService.list().length > 0`), (2) Projekt gewählt, mit dem Snippet aus der bestehenden Projects-Logik (wiederverwenden, nicht kopieren), (3) „Teste es: frag Claude `skill_search code review`“. Wegklickbar, Zustand in `localStorage['tpr.onboarding.dismissed']`.

- [ ] **Step 1: Specs schreiben:** `shows token step as done when user has a token`, `hides when dismissed flag set`, `copy button copies same snippet as projects page`.
- [ ] **Step 2:** FAIL → implementieren → PASS.
- [ ] **Step 3:** Committen: `feat(ui): getting-started checklist on dashboard`.

---

## Phase 2 — Vollständiger Item-Workflow (je ein Detailplan)

| Paket | Inhalt | Akzeptanzkriterium |
|---|---|---|
| **2.1 Draft bearbeiten/verwerfen** (B2) | `PUT /items/{id}/versions/{vid}` (nur DRAFT, sonst 409), `DELETE` (nur DRAFT) | Eine PUBLISHED-Version zu bearbeiten liefert 409. Eine verworfene Draft taucht nicht mehr in der Liste auf. |
| **2.2 Rollback** (B3) | `PUT .../{vid}/republish`: DEPRECATED → PUBLISHED, die aktuelle PUBLISHED wird automatisch DEPRECATED | Nach dem Rollback liefert `load_skill` den alten Inhalt, der Cache ist invalidiert. |
| **2.3 Audit-Log** (B4) | Tabelle `audit_event(tenant_id, actor_id, action, target_type, target_id, details jsonb, at)` mit RLS. Geschrieben aus Item-, Version-, Membership- und Token-Services. `GET /audit?from&to&actor` (ADMIN). UI-Tab „Verlauf“ am Item und eine globale Seite. | Jede schreibende Operation erzeugt genau ein Event. Ein Viewer bekommt 403. |
| **2.4 Server-seitiger Bundle-Import/-Export** (B5) | `GET /items/{id}/export`, `POST /items/import` in **einer** Transaktion, mit Dry-Run-Modus (`?dryRun=true`) und Konfliktbericht | Ein Fehler beim dritten von fünf Items hinterlässt keine Items. |
| **2.5 Publish-Vorschau** | `GET /resolve?projectSlug&simulateVersionId=` liefert das effektive Set, als wäre der Draft veröffentlicht | Die UI zeigt den Unterschied zwischen Ist und Soll vor dem Publish. |
| **2.6 Freigabe (Vier-Augen-Prinzip)** (B7) | Für TENANT-Scope: DRAFT → `IN_REVIEW` → PUBLISHED. Freigeben darf nicht dieselbe Person, die eingereicht hat. Optional pro Mandant per Flag schaltbar. | Wer einreicht, bekommt beim eigenen Freigeben 403. |
| **2.7 Channel BETA klären** (B8) | Entscheiden: Opt-in pro Benutzer auf BETA oder Enum entfernen | Entweder Test „Beta-Opt-in-Nutzer bekommt BETA-Version“ oder Enum und Spalte entfernt. |
| **2.8 Deprecation-Hinweis** | Wenn eine abonnierte Version DEPRECATED wird, gibt `skill_search` im Ergebnis einen Hinweis aus. Außerdem ein Badge im UI. | Der MCP-Response enthält `deprecated: true` und einen Nachfolger. |

## Phase 3 — Qualität, Betrieb, Skalierung

| Paket | Inhalt |
|---|---|
| **3.1 OpenAPI-Typen** (B6, F6, T3) | Alle Controller auf Response-Records umstellen. Danach die TS-Modelle mit `openapi-typescript` generieren und in CI `git diff --exit-code` auf die generierten Dateien laufen lassen. |
| **3.2 E2E mit Playwright** (T2) | Fünf Kernflüsse gegen `docker compose`: Demo-Login, Item und Version anlegen und veröffentlichen, Abonnement und Opt-out, Token erzeugen, MCP-Aufruf mit dem neuen Token. Läuft als eigener CI-Job, nur auf `main`. |
| **3.3 Matrix für den zweiten Mandanten** (T4) | Zweiten Mandanten in den Testdaten anlegen (nur Testprofil). Ein parametrisierter Test ruft jeden `GET` und jede Mutation mit fremden IDs auf und erwartet 404. |
| **3.4 Frontend-Refactoring** (F4, F5) | `item-detail` in vier Komponenten aufteilen, das Template von `items` auslagern, Filter nur noch an einer Stelle. Die Spec-Anzahl darf nicht sinken. |
| **3.5 Mehrere Instanzen** (B9) | Rate-Limit über Postgres oder Redis. Cache-Invalidierung über `LISTEN/NOTIFY` (kein neues Infrastruktur-Teil). |
| **3.6 Embeddings** (B10) | Provider und Dimension festlegen, Migration auf die feste Dimension, Backfill testen. |
| **3.7 Kosten und Modell-Register** (B11, `TODO.md`) | `tpr_usage` um `model`, `tokens_in`, `tokens_out` und `cost_eur` erweitern (vom Client gemeldet). Tabelle `model_registry(model, allowed_data_classes[])`. Dashboard-Kachel „Kosten pro Projekt“. |
| **3.8 Observability** | Micrometer-Metriken für Cache-Trefferquote, Resolve-Latenz und MCP-Aufrufe pro Tool. Strukturierte Logs mit `tenantId` und `userId` im MDC. |

---

## Empfohlene Reihenfolge

1. **Phase 0** (etwa 1 Tag): CI zuerst, sonst ist jede weitere Grünmeldung ungesichert.
2. **Phase 1** (Tasks 1.1–1.5): Erst danach ist die Plattform ohne Entwickler nutzbar.
3. **2.1, 2.2, 2.3**: Draft-Edit, Rollback und Audit sind der Kern eines vertrauenswürdigen Workflows.
4. **3.1 + 3.2**: Typen und E2E, bevor die UI weiter wächst.
5. Danach nach Bedarf: 2.4–2.8, 3.3–3.8.

## Offene Fragen an dich

1. **UI-Sprache:** Bleibt sie Englisch, oder soll es Deutsch werden bzw. i18n mit beiden Sprachen?
2. **Vier-Augen-Freigabe (2.6):** Ist sie Pflicht, oder reicht das Audit-Log?
3. **Channel BETA (2.7):** Wird das gebraucht, oder kann es weg?
4. **Benutzeranlage:** Nur über OIDC-Provisionierung (Entra ID) oder auch manuell im UI (`POST /users`)? Task 1.3 geht davon aus, dass Benutzer schon existieren, also per OIDC oder Seed angelegt wurden.

# Changelog

Format nach [Keep a Changelog](https://keepachangelog.com/de/1.1.0/). Kein Release-Tag; die Einträge folgen der Git-Historie.

## [Unveröffentlicht]

### Changed
- **Gateway-Alias `test` (`427e881`):** Das Spring-Profil `test` schaltet die vorbereiteten Antworten nicht mehr ein. Der Alias ist nur aktiv, wenn `gateway.test-mode.enabled` wahr ist, und bleibt in den Profilen `prod`, `production` und `kubernetes` aus. Die JSON-Dateien liegen unter `backend/src/test/resources/gateway/fixed-replies/` und nicht mehr auf dem Laufzeit-Classpath. Nachweis: `TestResponseCatalogTest` 7/7, `GatewayStreamingTest` 7/7.

### Added
- Integrationstest `EventStoreConcurrencyIntegrationTest` (Testcontainers PostgreSQL, Spring Boot mit Zufallsport): gleichzeitige Einreichungen am Ereignisspeicher über acht Threads, jeder mit eigener Verbindung. Gleiches `event_id` mit gleichem Inhalt ergibt genau ein `accepted`, die übrigen `duplicate` und eine Zeile in der Datenbank. Gleiches `event_id` mit abweichendem Inhalt speichert genau eines, die übrigen werden mit `EVENT_ID_CONFLICT` abgelehnt. Verschiedene Ereignisse werden alle akzeptiert. Ergebnis 3 von 3 grün; ohne `ON CONFLICT` in `EventStoreService` schlagen zwei Fälle fehl (Mutationsprüfung). Der Lauf erfolgt in einer JVM über mehrere Verbindungen, nicht über zwei getrennte Prozesse.

## [2026-11-16] – Plattform-Konsolidierung (`company-mcp` + `company-skill-path` + `KANON`)

### Added
- **Vollständige Konsolidierung** von `company-skill-path` und `KANON` in `company-mcp` (Flyway `V24__consolidated_skill_governance_schema.sql`, `V25__seed_consolidated_skills.sql` mit `FORCE ROW LEVEL SECURITY` auf allen neuen Tabellen). Die Vorgänger-Repositories `Arnold1307/company-skill-path` und `Arnold1307/KANON` wurden dokumentiert und auf GitHub archiviert (`isArchived: true`).
- **Governed Skill Catalog & Detail (`/admin/skills`, `/admin/skills/:name`):** Facettierte Suche mit URL-Query-Param-Synchronisation (`q`, `category`, `level`, `platform`, `verified`, `sort`, `page`), native `pgvector`-Cosine-Similarity-Suche (`<=>`) mit JSONB-Fallback, Likes, Bewertungen, Kommentare, Watches, Dateien, Diff-Ansicht, Wirkungsanalyse (`ImpactReport`) und 1-Klick-Forking in den persönlichen Arbeitsbereich.
- **Personal Skills Workbench (`/admin/my-skills`):** Persönliche Skills mit unveränderlicher Versionshistorie, KI-Entwurfsassistent (SSE-Streaming), Live-Qualitätsprüfung, Benchmark-Simulation, ZIP-Export (mit kurzlebigem Download-Token) und direkter Übergabe an die Governance-Einreichung.
- **Community Discover (`/admin/discover`):** GitHub/GitLab-Repository-Registrierung mit SSRF-Schutz (`GitService`), `SKILL.md`-Vorschau und Katalog-Import.
- **Skill Eval Lab (`/admin/evals`):** Multi-Modell- und Multi-Varianten-Evaluation mit positiven (`mustContain`) und negativen (`mustNotContain`) Assertions sowie persistenter Lauf-Historie.
- **Rule Proposals (`/admin/proposals`):** Idempotenter Eingang (`POST /api/v1/rule-proposals` mit `X-Skill-Path-Token` oder `X-Company-Mcp-Token`) und Triage-Oberfläche (`ACCEPT` → erzeugt Entwurf / `DISMISS` mit Pflichtbegründung).
- **Governance Submissions, 6-Stufen-Qualitätskette & Release (`/admin/submissions`):** Einreichungs-Workflow (`DRAFT` → `IN_REVIEW` → `APPROVED` → `PUBLISHED` / `REJECTED` / `WITHDRAWN`), 6-stufige automatische Qualitätsprüfung inkl. Lizenzcheck und SSE-Fortschritt, Vier-Augen-Freigabe (`Author != Approver`), Eval-Attestierung, unveränderliche Tarball-Releases mit automatischer Synchronisation in `tpr_item` (`PUBLISHED`) sowie Notfall-Sperre (`Revoke` / Kill-Switch) mit zweistufiger Inline-Bestätigung.
- **Scope Installations & MCP Workspace (`/admin/installations`):** SemVer-Range-Auflösung (`^`, `~`, exakt), Update-Erkennung, Context-Budget-Rechner, `kanon.yaml` / `kanon.lock.yaml`-Manifest-Generator und fertige MCP-Client-Konfiguration.
- **Benachrichtigungen (`/admin/notifications` & Navbar-Glocke):** Live-SSE-Benachrichtigungsstrom mit automatischem Reconnect (Exponential Backoff) bei Verbindungsabbrüchen.
- **AI Governance & Audit-Chain (`/admin/ai-governance`, ADMIN):** Laufzeit-Konfiguration der KI-Routen (`draft`, `review`, `semver`, `embedding`, `eval`, `chat`), Tagesbudget-Überwachung, Team-/Kategorie-Verwaltung und kryptographische Prüfung der `governance_audit_log`-SHA-256-Hash-Kette.
- **Playwright E2E-Suite (`frontend/e2e/skill-hub.spec.ts`):** 6 End-to-End-Tests über alle konsolidierten Workflows gegen den laufenden Docker-Compose-Stack.

### Changed
- **Spring WebMVC + Virtual Threads:** Einheitlicher Servlet/WebMVC-Stack (`spring-boot-starter-webmvc` + `spring-ai-starter-mcp-server-webmvc`) mit aktivierten Java-21-Virtual-Threads.
- **CSRF- & Session-Härtung:** Reaktivierter CSRF-Schutz (`XSRF-TOKEN` / `X-XSRF-TOKEN`) für Cookie-/Session-basierte Browser-Zugriffe (`CsrfCookieFilter`, `SecurityConfig`), während Zustandslose PAT- (`Bearer ccr_...`) und Service-Token-Aufrufe ausgenommen bleiben.
- **Proxy-sicheres Rate-Limiting:** `server.forward-headers-strategy: native` aktiviert; `RateLimitingWebFilter` und `RateLimitFilter` werten `request.getRemoteAddr()` statt ungeprüfter `X-Forwarded-For`-Header aus.
- **Docker & DB-Rollen:** Backend-Container läuft als unprivilegierter User (`app`); wiederholbare Migration `R__align_app_role_password.sql` synchronisiert das Passwort der RLS-Rolle `tpr_app` über `${tpr_app_password}` (`TPR_APP_PASSWORD`).

## [2026-11-05]

### Added
- Modell-Registry je Mandant in der Datenbank (`tpr_model_approval`, V14, RLS). Pflege über `PUT /api/v1/models/registry` (ADMIN).
- Vergleichsprotokoll je Mandant (V15). Es speichert nur Kennzahlen, keine Prompts oder Ausgaben.
- Run-Ledger mit Modell-Herkunft; Kostenmeldung je Lauf über `POST /api/v1/analytics/kosten` mit Dienst-Token. Auswertung für ADMIN über `GET /api/v1/analytics/kosten` und `/laeufe`.
- Governance-Seite `/admin/governance` für Modell-Register und Lauf-Protokoll (ADMIN).

### Changed
- Katalog-Sync, Kostenmeldung und Vergleichsliste verlangen `COMPANY_MCP_SERVICE_TOKEN` im Header `X-Company-Mcp-Token`. Ohne gültigen Wert antwortet der Dienst mit 401.
- Sicherheitsauflagen SEC-1 bis SEC-5 durchgesetzt.

## [2026-11-02]

### Added
- Mitgliederverwaltung und Rollen über die API und das Frontend.

## [2026-10-27]

### Added
- Projekt-API (anlegen, umbenennen, löschen); CI-Pipeline für Backend und Frontend.
- Admin-APIs für Projekte, Mitglieder und Rollen.

### Changed
- Angular 22, Nx 24, TypeScript 6 (24. Oktober); typisierte Projekt-DTOs.

## [2026-10-25]

### Added
- Version-Lifecycle-Studio, interaktive Vorschau des wirksamen MCP-Sets, Item-Bundle-Import, Versionsvergleich, Export und Paginierung.

### Fixed
- Cross-Item-IDOR bei Versionen behoben; Cache partitioniert; Rate-Limits auf Token- und MCP-Endpunkten.

## [2026-10-24]

### Changed
- Härtung von Backend und Frontend (Sicherheit, RBAC, Signale, OnPush).

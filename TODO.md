# TODO – TPR-Plattform (`company-mcp`)

Stand nach der Konsolidierung von `company-mcp`, `company-skill-path` und `KANON` am **16.11.2026**.
Die Vorgänger-Repositories `Arnold1307/company-skill-path` und `Arnold1307/KANON` sind vollständig in `company-mcp` überführt und auf GitHub als `ARCHIVED` markiert.

## Abgeschlossen (Konsolidierung & Härtung)

- [x] **Plattform-Konsolidierung in `company-mcp`:** Alle Module aus `company-skill-path` (`personalskill`, `skillcatalog`, `discover`, `eval`, `ruleproposal`, `ai`) und `KANON` (`org`, `governance`, Submissions, 6-Stufen-Qualitätskette, 4-Augen-Freigabe, Eval-Attestierung, Tarball-Releases, Scope-Installationen, SSE-Notifications, Audit-Hash-Chain) in das Spring-Boot-4.2.0-Backend (Stand heute) und das Angular-22-Nx-Portal integriert.
- [x] **Mandantentrennung & RLS (`V24`–`V25`, `R__align_app_role_password.sql`):** Alle konsolidierten Tabellen unterliegen PostgreSQL `ENABLE + FORCE ROW LEVEL SECURITY` über die Rolle `tpr_app`.
- [x] **Interne Katalog-Synchronisation & Webhook-Kompatibilität:** Veröffentlichte Governance-Submissions synchronisieren ihren Skill-Inhalt direkt in `tpr_item` / `tpr_item_version` (`PUBLISHED`); die externen Sync-Endpunkte (`POST /api/v1/catalog/sync`, `POST /api/v1/items/sync-from-kanon` mit `X-Company-Mcp-Token`) bleiben für Drittsysteme kompatibel erhalten.
- [x] **Befund-Rückkanal & Triage (`/admin/proposals`):** Idempotente Annahme von Regelvorschlägen (`origin_system` + `external_source_id`, SHA-256-Hash) mit Annahme (`ACCEPT`) und begründungspflichtiger Ablehnung (`DISMISS`).
- [x] **Security- & Resilienz-Härtung:**
  - Session-basierter CSRF-Schutz (`XSRF-TOKEN` / `X-XSRF-TOKEN`) aktiv (`CsrfCookieFilter`, `SecurityConfig`), PAT- und Service-Token-Aufrufe ausgenommen.
  - Proxy-sicheres Rate-Limiting (`server.forward-headers-strategy: native`, keine ungeprüfte `X-Forwarded-For`-Auswertung).
  - Native `pgvector`-Cosine-Similarity-Suche (`<=>`) im `SemanticEmbeddingIndexer` mit automatischem JSONB-Fallback.
  - Automatischer SSE-Reconnect mit Exponential Backoff im Frontend (`sse-client.ts`).
  - Zweistufige Inline-Bestätigung vor destruktiven Aktionen (Versions-Widerruf, Submission zurückziehen, Skill-Installation entfernen).
- [x] **Durchgehende Testabdeckung:**
  - Backend: 543 Tests, 0 Failures, 0 Errors, 1 Skipped, voller Lauf am 2026-12-03 auf Commit `515f70a` (Unit- & Testcontainers-Integrationstests inkl. RLS, Governance-Lifecycle, CSRF, Default-Deny, Rate-Limiting, Skill-Katalog-Charakterisierung). Die frühere Zahl 550 stammte aus dem Working Tree mit uncommitteten Incident-Tests.
  - Hinweis: Nach dem Löschen einer Testklasse `target/` aufräumen (`mvn clean`), sonst läuft die kompilierte Klasse noch mit. Das hat hier eine Zahl um 3 aufgeblasen.
  - Frontend: Alle 5 Nx-Projekte (`admin`, `shared-api`, `shared-auth`, `shared-types`, `shared-ui`) mit Jest-Tests und ESLint grün.
  - E2E: 6 Playwright-Tests (`frontend/e2e/skill-hub.spec.ts`) gegen den vollen Docker-Compose-Stack verifiziert.

## Stand 2026-12-03

**Erledigt (Branch `chore/update-deps-java25-boot42`, lokal committet, nicht gepusht):**
- [x] **Java 25, Spring Boot 4.2.0, Spring AI 2.1.0** (`515f70a`): Enforcer, Dockerfile und CI auf Java 25. Verifiziert: `backend` `mvn verify` 543 Tests, 0 Failures, 0 Errors, 1 Skipped. OSV-Abfrage über 234 Maven-Laufzeitkoordinaten ohne bekannte Schwachstelle.
- [x] **Angular 22.3, Nx 24.1, Security-Pakete** (`515f70a`): `npm audit` 0 Vulnerabilities, Lint, Tests und Produktionsbuild grün, Playwright E2E 6/6.
- [x] **Content-Security-Policy für das Portal** (`84cb18e`): Browser-Probe auf sechs Admin-Seiten ohne Verletzung. Der Admin-Build setzt `inlineCritical: false`, damit kein Inline-Skript entsteht.
- [x] **OTLP-Export in Compose standardmäßig aus** (`84cb18e`): kein Rauschen mehr gegen `localhost:4318`.
- [x] **Laufender Stack** (Worktree `company-mcp-verify`, Commit `84cb18e`): alle drei Container healthy, `/actuator/health` UP, anonyme API-Aufrufe 401, Backend als Nicht-root-User `app`.

**Offen / Entscheidungen:**
- [ ] **Branch pushen und PR anlegen** (`chore/update-deps-java25-boot42`). Erst danach läuft `ci.yml` aus dem Branch auf GitHub, und der Read-Token für `sdlc-contracts` wird dort erstmals geprüft.
- [ ] **Uncommittete Arbeit im Hauptverzeichnis** (32 Dateien): Checkstyle-Plugin (`pom.xml`, `checkstyle.xml`, `Dockerfile`), `ci.yml` (+130 Zeilen, ungeprüft), Incident-Feedback-WIP (`IncidentFeedbackService`, `IncidentClosedListener`, `V30`), Aufteilung von `SkillCatalogService`. Entscheidung: als eigene Commits übernehmen oder verwerfen.
- [ ] **Bewusst zurückgestellte Updates:** `@angular/*` 22.3.2 (erst seit 2026-12-01, die Zwei-Wochen-Regel ist noch nicht erfüllt), `@types/node` 26 (Laufzeit ist Node 24), TypeScript 7 (Major, Angular-Support ungeprüft), `wiremock` 4.0 (Beta), `sdlc-contracts` 2.1.0 (internes Tag, eigenes Repo).
- [ ] **HSTS** in nginx erst mit TLS-Terminierung. Ohne TLS hat der Header keine Wirkung.
- [ ] **Anthropic-Parameter in Spring AI 2.1:** `temperature`, `topP` und `topK` gegen die echte Anthropic-API nicht geprüft. Nur relevant, wenn der Anthropic-Provider genutzt wird.

## Stand 2026-12-02

**Erledigt (lokal committet, Branch `hardening/fail-closed-security-and-docs`, noch nicht gepusht):**
- [x] **Default-deny:** `anyRequest().denyAll()` statt `permitAll()`, enge Allowlist (`dc32fca`).
- [x] **Datenklassifikation fail-closed:** unbekannter Wert wird `RESTRICTED` (`99a7866`).
- [x] **Postgres nur auf Loopback** im Compose (`7d2132a`).
- [x] **YAML-Guard-Test** gegen doppelte Schlüssel (`a7b1cd9`).
- [x] **Doku angeglichen:** Migrationskommentare ohne V26, CLAUDE.md-Migrationsliste bis V30 (`abb1fd9`).
- [x] **Raw-SQL geprüft:** kein Injection-Befund. Die `.formatted(...)`-Stelle in `SkillSearchService` (FTS-Suche) bekommt nur feste Fragmente; der Suchbegriff läuft als Bind-Parameter.

**Blocker:**
- [ ] **CI ist seit 27.11. rot.** Der Checkout des privaten Repos `Arnold1307/sdlc-contracts` schlägt mit `Repository not found` fehl, weil das Standard-`GITHUB_TOKEN` keinen Zugriff hat. In `.github/workflows/ci.yml` ist `token: ${{ secrets.CONTRACTS_READ_TOKEN }}` gesetzt. **Erledigt (2026-12-03):** Das PAT ist als Repo-Secret `CONTRACTS_READ_TOKEN` in `Arnold1307/company-mcp` hinterlegt und kann `sdlc-contracts` lesen. **Offen:** Der Lauf bestätigt das erst, wenn der Branch mit der geänderten `ci.yml` auf GitHub liegt.
- [~] **Branches auf GitHub:** `hardening/fail-closed-security-and-docs` ist seit 2026-12-03 auf `origin` (Tracking gesetzt, noch ohne PR). Noch nur lokal: `fix/config-duplicate-key-contracts-2.1.0` (in `company-mcp`) sowie `release/2.1.0` mit Tag `v2.1.0` (in `sdlc-contracts`).

**Entscheidungen:**
- [ ] **Fehlende Datenklassifikation:** Hat ein Skill eine Modellangabe, aber keine Klassifikation, gilt heute `INTERNAL`. Die 16 Seed-Skills in `V25` haben weder Modell noch Klassifikation, betroffen sind also nur selbst angelegte Skills mit Modellangabe. Vorschlag: `RESTRICTED`, mit Test.
- [ ] **Audit-Log append-only machen?** `governance_audit_log` erlaubt der Rolle `tpr_app` UPDATE und DELETE. Die Hash-Kette erkennt eine Änderung (`GovernanceAuditChainIntegrationTest`), verhindert sie aber nicht. Vorschlag: `REVOKE UPDATE, DELETE` per Migration; vorher klären, wie die Rolle in Produktion angelegt wird, sonst bricht die Migration.
- [ ] **Frontmatter-Fehler bei Releases:** `ReleaseService` übernimmt kaputtes YAML im Skill-Header als leere Metadaten. Seit 2026-12-03 wird das als WARN geloggt (`ReleaseServiceFrontmatterTest`), nicht mehr still. Strikt machen würde Releases ablehnen, die heute durchgehen. Entscheidung: ablehnen oder weiter tolerieren.
- [ ] **`/actuator/prometheus` öffentlich lassen?** Aktuell bewusst öffentlich. Das Repo enthält keine Scrape-Konfiguration. Wenn der Endpunkt nur intern erreichbar sein soll, über Netzwerk oder Service-Token lösen.

**Offen (Qualität):**
- [ ] **Uncommittete Incident-Arbeit:** 15 Dateien (u. a. `IncidentClosedListener`, `V30__incident_closed.sql`) sind nicht committet. `SecurityConfig.java` enthält dafür noch die Zeile `/api/v1/incidents/closed`.
- [~] **Große Klassen aufteilen:** `SkillCatalogService` ist von 1269 auf 641 Zeilen gesunken. Ausgelagert: Watches, Likes, Kommentare, Bewertungen und Issues nach `SkillSocialService` (295 Zeilen), Suche, Facetten und Trends nach `SkillSearchService` (345 Zeilen), Dateien, Diff und ZIP-Export nach `SkillFileService` (105 Zeilen). Offen: Veröffentlichung (`publishVersion`, `createDirectSkill`) und Versionsabfragen aus `SkillCatalogService` lösen, außerdem `IncidentFeedbackService` (596) und `SubmissionService` (585). Die Tests dafür: `SkillCatalogCharacterizationTest` (14), `SkillCatalogVersionCharacterizationTest` (3), `SkillSearchCharacterizationTest` (12) und die Governance-Integration.
- [~] **Fehlerbehandlung prüfen:** `GlobalExceptionHandler` hat bereits eine Catch-all-Regel (`Exception.class`, loggt mit `log.error`). Erledigt (2026-12-03, nur Logging, Verhalten unverändert): Embedding-Parsing in `SemanticEmbeddingIndexer`, `upgradeAll` in `InstallationService`, Benachrichtigungen in `NotificationEventListener` (jetzt WARN statt DEBUG), Frontmatter und JSON-Serialisierung in `ReleaseService`. Offen: die übrigen `catch (Exception …)`-Stellen im Code prüfen. Die meisten sind bewusst.
- [ ] **CI-Lücken:** Playwright-E2E, Docker-Build, Backend-Lint und Dependency-/CVE-Scan fehlen in der CI.

## Stand 29.11.2026

- [x] **Gateway-Alias `test`:** Antworten liegen nur auf der Test-Classpath (`src/test/resources/gateway/fixed-replies/`). Das Spring-Profil `test` schaltet sie nicht ein. Aktiv nur mit `gateway.test-mode.enabled=true` und außerhalb von `prod`, `production`, `kubernetes` (`427e881`).

## Offene Ausbaupunkte (Roadmap)

- [ ] **Automatische Regressionsläufe bei Modellwechsel:** Bei Änderung einer Modellfreigabe im Modell-Register (`/admin/governance`) optional einen automatischen Hintergrund-Eval-Lauf für produktiv installierte Skills anstoßen.
- [x] **Mandantenspezifische Service-Tokens (umgesetzt):** `X-Company-Mcp-Token` kann pro Mandant in der Tabelle `tpr_service_token` (V27, nur Hash, RLS) verwaltet werden. Der globale `COMPANY_MCP_SERVICE_TOKEN` bleibt als Fallback. Offen: Oberfläche unter `/admin`.
- [ ] **Provenance-Signatur für externe Git-Importe:** Neben der bestehenden Lizenzprüfung (`LicenseCheck`) und dem SSRF-Schutz (`GitService`) optional Commit-Signaturen (GPG/SSH) beim Import über `/admin/discover` verifizieren.

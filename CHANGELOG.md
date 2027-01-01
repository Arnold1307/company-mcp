# Changelog

Format nach [Keep a Changelog](https://keepachangelog.com/de/1.1.0/). Kein Release-Tag; die Einträge folgen der Git-Historie.

## [Unveröffentlicht]

### Added
- **Dienst-Tokens im Portal (`/admin/service-tokens`):** Mandanten-Admins legen Tokens für Dienste an, wählen den Lesezugriff auf Ereignisse und sperren sie. Bisher ging das nur über die API. Der Klartext erscheint einmal; Standard ist „nur senden“. Tests: `service-tokens.component.spec.ts` (5), `e2e/service-tokens.spec.ts` (2).

### Fixed
- **Problemmeldungen kommen an:** Zu gemeldeten Skill-Problemen fehlten Audit-Eintrag und Benachrichtigung, weil beide in der schon abgeschlossenen Transaktion geschrieben wurden.
- **Freigabe ohne Rollenangabe:** Die Entscheidung zählt jetzt für eine noch fehlende Freigabe. Bisher blieb eine Projekt-Einreichung `IN_REVIEW`, wenn Kuratoren oder Admins sie im Portal freigaben.
- **Name und Admin-Menü nach dem Neuladen:** Mit gespeichertem Token lud das Portal das Profil nach einem Neuladen nicht nach. Der Name fehlte („Welcome, .“), und „Members“, „Audit Log“ und „Service Tokens“ verschwanden bis zur nächsten Anmeldung. `authGuard` holt das Profil jetzt nach.
- **Entra-Anmeldung nutzbar:** Nach der Anmeldung fehlte der API der interne Nutzer; die vorhandene Kontoanlage wurde nie aufgerufen. Jetzt entsteht das Konto bei der Anmeldung, und Rollen sowie Sperren werden bei jeder Anfrage aus der Datenbank gelesen. Unbekannte Mandanten und deaktivierte Konten landen wieder auf der Login-Seite. Zwei Personen mit gleichem Anzeigenamen können sich beide anmelden. Voraussetzung: Die `tenant.id` entspricht der Entra-Mandanten-ID (`tid`). Test: `EntraLoginIntegrationTest` (5) gegen einen lokalen Anmeldedienst mit signierten Tokens, nicht gegen echtes Entra.
- **Abmelden beendet die Sitzung:** `POST /api/v1/auth/logout` gab es im Backend nicht, obwohl das Portal es aufruft.
- **Admin-Menü sichtbar:** `/api/v1/auth/me` liefert jetzt die Mandantenrolle als `role`. Das Portal fragte sie ab, das Backend sendete sie nie; „Members“, „Audit Log“ und „AI & Audit Ops“ fehlten deshalb auch für Admins im Menü.

### Security
- **Freigaben gelten nur für den geprüften Inhalt:** Jedes erneute Einreichen beginnt eine neue Freigaberunde (`V36__approval_review_rounds.sql`, `approval.superseded_at`). Bisher zählten Freigaben aus der Zeit vor einer Änderung weiter. Betroffene Einreichungen im Status `APPROVED` gehen bei der Migration zurück auf `IN_REVIEW`. Entscheidungen und Statuswechsel laufen unter einer Zeilensperre. Test: `SubmissionApprovalRoundIntegrationTest`.
- **Zurückgezogen bleibt zurückgezogen:** Das Ergebnis der Prüf-Pipeline öffnet eine inzwischen zurückgezogene Einreichung nicht wieder.
- **Neue Skills nur mit Freigabe einer zweiten Person:** Anlegen (`POST /api/v1/skills`), Import, Regelvorschlag und Team-Veröffentlichung erzeugen für `COMPANY`- und `PROJECT`-Scopes eine Einreichung, statt direkt zu veröffentlichen (`SkillPublisher`, `GovernedSkillPublisher`, `V37__skill_publication_by_submission.sql`). Nur der eigene persönliche Scope wird weiter sofort veröffentlicht, blockierende Sicherheitsbefunde werden dort abgelehnt (`SECURITY_FINDINGS_BLOCKING`). **API-Änderung:** Die ersten drei Endpunkte antworten mit `SkillPublicationDto` (`published`, `skillId`, `submissionId`, `submissionKey`, `submissionState`) statt `SkillDetailDto`. Persönliche Skills und Regelvorschläge werden nach dem Release mit dem Skill verknüpft. Test: `SkillPublicationIntegrationTest` (5).
- **Keine Freigabe eigener Texte:** Wer die Dateien einer fremden Einreichung zuletzt geschrieben hat, kann sie nicht selbst freigeben (`submission.content_by`).
- `minimatch` 11.0.22 und `parse5` 8.1.1 schließen gemeldete Lücken in den Entwicklungsabhängigkeiten.
- **Projekt-Admins sind keine Mandanten-Admins mehr:** Eine `ADMIN`-Rolle auf einem einzelnen Projekt ergab `ROLE_ADMIN` für den ganzen Mandanten. Damit ließen sich unter anderem Dienst-Tokens anlegen und Einträge fremder Projekte ändern. Außerhalb des eigenen Projekts gilt nun `ROLE_EDITOR`, wie bei Projekt-Editoren. Test: `MembershipApiIntegrationTest.projectOnlyAdmin_hasNoTenantAdminRights_butKeepsTheOwnProject`.
- **`/actuator/prometheus` abgesichert (`55b39ca`):** `SecurityConfig` verlangt den globalen Service-Token (`X-Company-Mcp-Token`) oder `ADMIN`/`PLATFORM_ADMIN` (anonym/falsches Token → 401, Nicht-Admin → 403). `frontend/nginx.conf` leitet nur noch `/actuator/health` weiter und blockiert alle übrigen `/actuator`-Pfade mit 404. Tests: `DefaultDenySecurityIntegrationTest` (6/6), `ReviewEventMetricsIntegrationTest` (3/3), CI-Laufzeitprüfung.
- **Seed-Skills klassifiziert & `targetModel` fail-closed (`8198e94`, `V32__classify_seed_skills.sql`):** Alle 16 Seed-Skills (inkl. JSON-`TOOL_DEFINITION`s) sind explizit als `INTERNAL` klassifiziert. `ModelRegistryService.extractClassification` liest auch JSON-Klassifikationsfelder; fehlende Klassifikation gilt bei `load_skill`, `getPrompt` (mit `targetModel`) sowie `ModelRegistryService.checkCompliance` fail-closed als `RESTRICTED`. Tests: `ModelRegistryTest` (24/24), `McpIntegrationTest` (14/14), `PromptSkillAdapterIntegrationTest` (9/9).
- **Striktes YAML-Frontmatter bei Releases (`ee11601`):** `ReleaseService.parseFrontmatter` lehnt fehlerhaftes, ungeschlossenes oder nicht-objektartiges YAML-Frontmatter mit `BadInputException` (`FRONTMATTER_INVALID`, HTTP 400) ab, bevor Bundle oder Katalog geschrieben werden. Test: `ReleaseServiceFrontmatterTest` (7/7).
- **Fehlende Datenklassifikation fail-closed (`b866a33`):** Inhalt mit Modellangabe, aber ohne Klassifikation gilt in `ModelRegistryService.validateContentCompliance` als `RESTRICTED` statt `INTERNAL`. Test: `ModelRegistryTest` (22/22).
- **Audit-Log append-only (`2a959c1`, `V31__governance_audit_log_append_only.sql`):** `tpr_app` hat auf `governance_audit_log` nur noch SELECT/INSERT; ein Trigger lehnt UPDATE/DELETE/TRUNCATE ab. Test: `GovernanceAuditChainIntegrationTest` (5/5).
- **Nginx-Hardening (`frontend/nginx.conf`, `frontend/Dockerfile`):** Upgrade auf `nginx:1.28-alpine`, `server_tokens off;` sowie explizite Security-Header (`X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: strict-origin-when-cross-origin`, `Permissions-Policy: camera=(), microphone=(), geolocation=()`) auf `server`-Ebene und in den `location`-Blöcken mit eigenen `add_header`-Direktiven (`location ~* ...`, `location = /index.html`).
- **CVE- und Dependency-Härtung (`backend/pom.xml`, `frontend/package.json`):** npm `overrides` (`http-proxy-middleware: 4.2.2`, `terser: 5.51.4`, `glob: 14.0.6`, `minimatch: 11.0.9`) schließen alle 21 transitiven devDependency-Advisories (`npm audit --omit=dev` und `npm audit`: 0 Vulnerabilities). Im Backend ersetzt `io.github.openhtmltopdf:openhtmltopdf-pdfbox:1.1.114` (PDFBox/XMPBox `3.0.8`) die EOL-Version `com.openhtmltopdf:1.0.10`; `commons-compress` `1.28.0` und `okio`/`okio-jvm` `3.18.2` aktualisiert (Spring Security `7.2.0`, Tomcat `11.0.27`, Netty `4.2.20.Final` über Boot `4.2.0`).
- **Default-deny (`dc32fca`):** `anyRequest().permitAll()` ist durch `anyRequest().denyAll()` ersetzt. Außerhalb von `/api/**` ist nur explizit Freigegebenes öffentlich: Health-Probe `/actuator/health`, `/actuator/prometheus` (bewusst, das Repo enthält keine Scrape-Konfiguration), `/llm/**` (die Controller prüfen `X-Company-Mcp-Token` selbst) und `/error`. Test: `DefaultDenySecurityIntegrationTest` (3/3).
- **Datenklassifikation fail-closed (`99a7866`):** Ein vorhandener, aber unbekannter Klassifikationswert (z. B. `geheim` oder ein Tippfehler) wird als `RESTRICTED` gewertet, nicht mehr als `INTERNAL`. Ohne Angabe bleibt das Verhalten unverändert (`INTERNAL`); das ist eine offene Entscheidung, siehe `TODO.md`. Test: `ModelRegistryTest` (19/19).
- **Dev-Datenbank nur auf Loopback (`7d2132a`):** Postgres in `docker-compose.yml` ist auf `127.0.0.1:5432` gebunden statt auf allen Schnittstellen.
- **Content-Security-Policy für das Portal (`84cb18e`, `frontend/nginx.conf`):** `script-src 'self'`, `connect-src 'self'`, `object-src 'none'`, `base-uri 'self'`, `form-action 'self'`, `frame-ancestors 'none'`. `style-src` erlaubt `'unsafe-inline'`, weil Angular und die Templates Inline-Styles nutzen. Gilt nur für SPA-Index und Fallback, Backend-Routen (Swagger UI) bleiben ausgenommen. Der Admin-Build setzt `optimization.styles.inlineCritical: false` (`frontend/apps/admin/project.json`), damit Beasties kein Inline-Skript erzeugt. Trade-off: Critical CSS ist nicht mehr inline. Nachweis: Browser-Probe auf sechs Admin-Seiten ohne CSP-Verletzung, E2E 6/6.

### Fixed
- **CI wieder grün (seit 04.12.2026):** Das Secret `CONTRACTS_READ_TOKEN` für den Checkout von `sdlc-contracts` ist gesetzt; die CI prüft zusätzlich Checkstyle, `data-init`, `npm audit`, Trivy, Docker-Build und Playwright-E2E (`10f71cf`, `d6caf2e`).
- **Doppelter Konfigurationsschlüssel (`811c047`):** `company-mcp:` stand zweimal in `application.yml`. Der Spring-Kontext startete nicht, 342 Integrationstests schlugen fehl. Der `incidents`-Block ist in den bestehenden Block verschoben.
- **Regressionsschutz für die YAML-Datei (`a7b1cd9`):** `ApplicationYamlTest` lädt `application.yml` mit einem strikten SnakeYAML-Loader und lehnt doppelte Schlüssel ab, ohne Datenbank.

### Changed
- **`IncidentFeedbackService` aufgeteilt (`651dffb`):** `IncidentForwarder` und `SpecCandidateResolver`, 595 → 386 Zeilen. Neu: `IncidentForwarderTest` (6).
- **`EvidenceBuilder` aufgeteilt (`f7e147a`):** `EvidenceGaps` und `EvidencePayload`, 511 → 350 Zeilen.
- **`QualityChecks` aufgeteilt (`92b70b3`):** `LicenseCheck`, `SemverCheck`, `SkillFrontmatter`, 473 → 303 Zeilen. Neu: `LicenseAndSemverCheckTest` (14).
- **`SubmissionService` aufgeteilt (`e4f77d9`):** `SubmissionReviewCommentService` und `MergeRequestStatusSync`, 585 → 493 Zeilen. Neu: `SubmissionReviewAndMrPollCharacterizationTest` (4).
- **OTLP-Export in Compose standardmäßig aus (`84cb18e`, `docker-compose.yml`):** `MANAGEMENT_TRACING_EXPORT_OTLP_ENABLED`, `MANAGEMENT_OTLP_METRICS_EXPORT_ENABLED` und `MANAGEMENT_LOGGING_EXPORT_OTLP_ENABLED` folgen `OTEL_*_EXPORT_ENABLED` (Default `false`). Vorher liefen laufend Connection-Refused-Fehler gegen `localhost:4318`.
- **Doku-Korrektur (`84cb18e`):** Container-Tabelle in `CLAUDE.md` nennt jetzt `eclipse-temurin:25-jre-alpine` und `nginx:1.28-alpine`. Testanzahl in `TODO.md`, `CLAUDE.md` und `CHANGELOG.md` auf 543 (Commit-Stand) korrigiert.
- **Java 25, Spring Boot 4.2.0 & Spring AI 2.1.0 (`backend/pom.xml`, `data-init/pom.xml`, `backend/Dockerfile`, `.github/workflows/ci.yml`):** Upgrade auf Java `25` (`maven:3.9-eclipse-temurin-25`, `eclipse-temurin:25-jre-alpine`, Enforcer `[25,)`), `spring-boot-starter-parent` `4.2.0` (PostgreSQL `42.7.14`, Flyway `12.11.0`), `spring-ai-bom` `2.1.0`, `springdoc-openapi-starter-webmvc-ui` `3.2.1` und `wiremock-standalone` `3.13.2`. Tests: `backend` `mvn -B test` (543 Tests, 0 Failures/Errors, 1 Skipped; Stand `515f70a`, Testanzahl im Commit-Stand korrigiert), `data-init` `mvn -B test` (3 Tests).
- **Angular 22.3, Nx 24.1 & ESLint 10 (`frontend/package.json`, `frontend/package-lock.json`, `item-detail.component.ts`):** Upgrade auf Angular `22.3.0`, Nx `24.1.0`, `angular-eslint` `22.8.0`, `typescript-eslint` `^8.74.0`, `eslint` `^10.0.1`, `prettier` `^3.10.2`, `jest-util` `30.5.1` und `@playwright/test` `^1.65.2`; redundante Zuweisung `= 'NEW'` in `item-detail.component.ts` für ESLint 10 (`no-useless-assignment`) entfernt. Verifikation: `npm run lint` (4/4), `npm test` (5/5), `npm run build` (2/2), Live-Docker-Compose (`tpr-postgres`, `tpr-backend`, `tpr-frontend` healthy), Playwright E2E (`6/6` passed).
- **sdlc-contracts 2.1.0 (`8d97047`):** `pom.xml` und der CI-Checkout (Tag `v2.1.0`) sind auf 2.1.0 gesetzt. Der Tag liegt in `sdlc-contracts` auf Branch `release/2.1.0` (Commit `de5bf19`). **Die CI ist derzeit rot:** Der Checkout des privaten Repos braucht ein Read-Token als Secret (offen, siehe `TODO.md`).
- **Doku-Angleichung (`abb1fd9`):** Migrationskommentare verweisen auf `R__align_app_role_password.sql` statt auf die nicht vorhandene V26. Die Migrationsliste in `CLAUDE.md` ist um V28–V30 ergänzt, die Lücken V22 und V26 sind benannt.
- **Social-Funktionen aus `SkillCatalogService` ausgelagert (`4f47726`):** Watches, Likes, Kommentare, Bewertungen und Issue-Meldungen liegen in `SkillSocialService` (295 Zeilen). Der Controller ruft den neuen Service für diese Endpunkte direkt auf; die Sichtbarkeitsprüfung bleibt in `SkillCatalogService.resolveVisibleOrThrow`. Die HTTP-Verträge ändern sich nicht.
- **Suche aus `SkillCatalogService` ausgelagert:** Liste, Facetten und Trends (`GET /api/v1/skills`, `/facets`, `/trends`) liegen in `SkillSearchService` (345 Zeilen). Die HTTP-Verträge ändern sich nicht.
- **Dateien, Diff und ZIP-Export ausgelagert:** `SkillFileService` (105 Zeilen) übernimmt `GET .../files`, `.../file`, `.../diff` und `.../export-zip`. `SkillCatalogService` sinkt damit von 1029 auf 641 Zeilen. Die HTTP-Verträge ändern sich nicht.
- **Gateway-Alias `test` (`427e881`):** Das Spring-Profil `test` schaltet die vorbereiteten Antworten nicht mehr ein. Der Alias ist nur aktiv, wenn `gateway.test-mode.enabled` wahr ist, und bleibt in den Profilen `prod`, `production` und `kubernetes` aus. Die JSON-Dateien liegen unter `backend/src/test/resources/gateway/fixed-replies/` und nicht mehr auf dem Laufzeit-Classpath. Nachweis: `TestResponseCatalogTest` 7/7, `GatewayStreamingTest` 7/7.
- **Audit-Prüfung meldet Fehler laut (`GovernanceAuditService`):** Schlägt der geplante Ketten-Check für einen Mandanten fehl, steht das jetzt als ERROR im Log statt auf DEBUG. Verwirft `toCanonicalJson` Details, steht dazu eine WARN-Meldung im Log. Das Verhalten der Kette bleibt gleich.
- **Stille Fehlerpfade loggen:** `ReleaseService` meldet kaputtes Frontmatter und eine fehlgeschlagene Metadaten-Serialisierung als WARN statt sie still zu verschlucken. `InstallationService.upgradeAll` loggt einen übersprungenen Upgrade als WARN und arbeitet weiter. `SemanticEmbeddingIndexer` überspringt eine unlesbare Embedding-Zeile mit WARN. `NotificationEventListener` hebt fehlgeschlagene Benachrichtigungen von DEBUG auf WARN. Das Verhalten ändert sich nicht.

### Added
- Charakterisierungstests für den Skill-Katalog: `SkillCatalogCharacterizationTest` (14 Tests, `dae10d3`, `0ec8035`, `8cc51f6`) deckt die REST-Grenze ab (Detail, 404, Auth, Like, Watch, Kommentar, Rating, Rating-Liste, ZIP-Export, Dateien, Diff, Usage, Issues, Anlage). `SkillCatalogVersionCharacterizationTest` (3 Tests, `742595f`) prüft den Diff zwischen zwei echten Versionen und die Regeln von `publishVersion` (Duplikat und niedrigere Version werden abgelehnt).
- `SkillSearchCharacterizationTest` (12 Tests): Sortierung (`popular`, `recent`, `rating`, `relevance`), Paging und Grenzen, Filter (Kategorie, verifiziert, Mindestbewertung), Konsistenz zwischen Suche und Facetten, Trends. Die Suche hatte bisher keinen Test auf REST-Ebene.
- `GovernanceAuditChainIntegrationTest` (3 Tests): Die Audit-Hash-Kette war bisher ungetestet. Geprüft werden eine gültige Kette nach dem Schreiben, die Erkennung einer geänderten Zeile an genau dieser Stelle und das Verhalten bei nicht serialisierbaren Details (gespeichert als `{}`).
- Test der Portal-Fehlerbehandlung `GlobalExceptionHandlerTest` (`b5d47e3`) sichert den Catch-all des `GlobalExceptionHandler` ab.
- Integrationstest `EventStoreConcurrencyIntegrationTest` (Testcontainers PostgreSQL, Spring Boot mit Zufallsport): gleichzeitige Einreichungen am Ereignisspeicher über acht Threads, jeder mit eigener Verbindung. Gleiches `event_id` mit gleichem Inhalt ergibt genau ein `accepted`, die übrigen `duplicate` und eine Zeile in der Datenbank. Gleiches `event_id` mit abweichendem Inhalt speichert genau eines, die übrigen werden mit `EVENT_ID_CONFLICT` abgelehnt. Verschiedene Ereignisse werden alle akzeptiert. Ergebnis 3 von 3 grün; ohne `ON CONFLICT` in `EventStoreService` schlagen zwei Fälle fehl (Mutationsprüfung). Der Lauf erfolgt in einer JVM über mehrere Verbindungen, nicht über zwei getrennte Prozesse.
- `ReleaseServiceFrontmatterTest` (4 Tests, ohne Datenbank): gültiges Frontmatter ohne Warnung, kaputtes YAML und Nicht-Mapping werden ignoriert und geloggt, Markdown ohne Frontmatter bleibt still.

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

# TODO – TPR-Plattform (`company-mcp`)

Stand **01.01.2027**. Die Vorgänger-Repositories `Arnold1307/company-skill-path` und `Arnold1307/KANON` sind seit dem 16.11.2026 vollständig in `company-mcp` überführt und auf GitHub als `ARCHIVED` markiert.

## Offen

**CI & offene PRs (29.12.2026):**
- [x] Dependabot PR #25 ist gemergt (`d99667f`, 29.12.); `.github/workflows/ci.yml` nutzt `secrets.CONTRACTS_READ_TOKEN || github.token`, die CI auf `main` ist grün.
- [ ] **Zweitfreigabe in der Registry:** `/admin/items` lässt Admins und Projekt-Editoren weiter allein veröffentlichen. Entscheiden, ob dort dieselbe Regel gelten soll wie im Skill-Katalog.
- [x] Frontend-Tests `shared-api:test` (einmaliger transienter Parallel-Flake unter Maven-/Docker-Last am 29.12.): 3 anschließende parallele uncached Nx-Läufe stabil grün (5/5 Projekte, 287/287 Tests).
- [ ] `sdlc-contracts` 2.2.0 in `README.md`/CI bereits aktiv (veralteter Hinweis `2.1.0` unten korrigiert).

**Entscheidungen:**
- [x] **HSTS** in nginx umgesetzt (wirkt hinter TLS-Terminierung / `compose.prod.yml` / VPS-Caddy).

**Qualität:**
- [x] **Große Klassen aufteilen:** Erledigt: `SkillCatalogService` (1269 → 372, plus `SkillVersionService`), `IncidentFeedbackService` (595 → 386), `SubmissionService` (585 → 493), `EvidenceBuilder` (511 → 350), `QualityChecks` (473 → 303). Bewusst nicht weiter aufgeteilt: `OrgService` (467, viele kurze CRUD-Methoden, 16 Aufrufer) und die Gateway-Klassen `ProviderClient` (442), `LedgerWriter` (439), `GatewayService` (423) auf dem latenzoptimierten Pfad (WS-03). Nur bei konkretem Änderungsbedarf anfassen.
- [~] **Fehlerbehandlung prüfen:** 58 `catch (Exception …)`-Stellen in `backend/src/main`. Die meisten sind bewusst (fehlertolerante Weiterleitung, Scheduler). Geprüft und mit Logging versehen: `SemanticEmbeddingIndexer`, `InstallationService.upgradeAll`, `NotificationEventListener`, `ReleaseService`.

**Bewusst zurückgestellte Updates:**
- [ ] `@angular/*` (aktuell 22.3.4), `@types/node` 26 (Laufzeit ist Node 24), TypeScript 7 (Major, Angular-Support ungeprüft), `wiremock` 4.0 (Beta). (`sdlc-contracts` liegt bereits auf `2.2.0`.)
- [ ] **Anthropic-Parameter in Spring AI 2.1:** `temperature`, `topP` und `topK` gegen die echte Anthropic-API nicht geprüft. Nur relevant, wenn der Anthropic-Provider genutzt wird.

## Roadmap

- [ ] **Automatische Regressionsläufe bei Modellwechsel:** Bei Änderung einer Modellfreigabe im Modell-Register (`/admin/governance`) optional einen Hintergrund-Eval-Lauf für produktiv installierte Skills anstoßen. (Grundlage seit V29: `tpr_regression_run`.)
- [x] **Oberfläche für mandantenspezifische Service-Tokens** unter `/admin/service-tokens` (23.12.2026).
- [ ] **Provenance-Signatur für externe Git-Importe:** Neben `LicenseCheck` und SSRF-Schutz (`GitService`) optional Commit-Signaturen (GPG/SSH) beim Import über `/admin/discover` prüfen.

## Erledigt

**06.12.2026 (Branch `hardening/strict-classification-frontmatter-actuator`, `mvn -B clean verify`: 593 Tests, 0 Failures/Errors, 1 Skipped, Checkstyle grün):**
- [x] **Seed-Skills klassifiziert & `targetModel` fail-closed (`V32__classify_seed_skills.sql`, `8198e94`):** Alle 16 Seed-Skills (9 in `tpr_item_version`, 5 in `skill_version`/`skill_file`, 2 in `personal_skill`) plus Beispiel-Einreichung und Regelvorschlag tragen explizit `classification: INTERNAL` (bei JSON-`TOOL_DEFINITION` als JSON-Feld `"classification":"INTERNAL"`). `ModelRegistryService.extractClassification` liest auch JSON-Tool-Definitionen; fehlende Klassifikation bei `load_skill`, `getPrompt` (mit `targetModel`) und `ModelRegistryService.checkCompliance` gilt jetzt fail-closed als `RESTRICTED`. Tests: `ModelRegistryTest` (24), `McpIntegrationTest` (14), `PromptSkillAdapterIntegrationTest` (9).
- [x] **Striktes YAML-Frontmatter bei Releases (`ee11601`):** `ReleaseService.parseFrontmatter` lehnt fehlerhaftes, ungeschlossenes oder nicht-objektartiges YAML-Frontmatter mit `BadInputException` (`FRONTMATTER_INVALID`, HTTP 400) ab, noch bevor Bundle oder Katalog verändert werden. Test: `ReleaseServiceFrontmatterTest` (7).
- [x] **`/actuator/prometheus` abgesichert (`55b39ca`):** `SecurityConfig` verlangt den globalen Service-Token (`X-Company-Mcp-Token`) oder eine `ADMIN`/`PLATFORM_ADMIN`-Rolle (anonym/falsches Token → 401, Nicht-Admin → 403). `frontend/nginx.conf` leitet nur `/actuator/health` weiter und liefert für alle übrigen `/actuator`-Pfade 404. Tests: `DefaultDenySecurityIntegrationTest` (6), `ReviewEventMetricsIntegrationTest` (3), CI-Laufzeitprüfung.
- [x] **PR #9 in `main` gemergt und `origin/master` gelöscht.**

**06.12.2026 (in `main` über PR #9, `mvn -B clean verify`: 581 Tests, 0 Failures/Errors, 1 Skipped, Checkstyle grün):**
- [x] **Fehlende Datenklassifikation fail-closed:** Inhalt mit Modellangabe, aber ohne Klassifikation gilt in `ModelRegistryService.validateContentCompliance` als `RESTRICTED` statt `INTERNAL` (`b866a33`, 3 neue Tests in `ModelRegistryTest`).
- [x] **Audit-Log append-only** (`V31__governance_audit_log_append_only.sql`, `2a959c1`): `tpr_app` hat auf `governance_audit_log` nur noch SELECT/INSERT, ein Trigger lehnt UPDATE/DELETE/TRUNCATE ab (Muster wie `sdlc_event` in V20). Die Rolle legt V5 bei Bedarf an, die Migration bricht also auch auf frischen Datenbanken nicht. Tests: `GovernanceAuditChainIntegrationTest` (5).
- [x] **`IncidentFeedbackService` aufgeteilt** (`651dffb`): `IncidentForwarder` (ai-learning/SpecLab) und `SpecCandidateResolver`. Neu: `IncidentForwarderTest` (6), die Weiterleitung war vorher ungetestet.
- [x] **`EvidenceBuilder` aufgeteilt** (`f7e147a`): `EvidenceGaps` (Lücken-Erkennung) und `EvidencePayload` (typisierter Payload-Zugriff). Abgesichert durch `EvidenceBuilderTest` (20) und die übrigen Evidence-Tests (59 gesamt).
- [x] **`QualityChecks` aufgeteilt** (`92b70b3`): `LicenseCheck` (Stufe LICENSE), `SemverCheck` (Stufe SEMVER), `SkillFrontmatter`. Neu: `LicenseAndSemverCheckTest` (14), vor dem Umbau gegen den alten Code grün.
- [x] **`SubmissionService` aufgeteilt** (`e4f77d9`): `SubmissionReviewCommentService` und `MergeRequestStatusSync`. Neu: `SubmissionReviewAndMrPollCharacterizationTest` (4), vor dem Umbau gegen den alten Code grün.

**04.12.2026 (auf `main`, CI grün seit Lauf `47284956972`):**
- [x] **CI vollständig:** Checkstyle als Build-Gate, `data-init`-Tests, `npm audit`, Trivy-Scan (high/critical), Docker-Build mit Laufzeitprüfung (Health, Default-Deny, Security-Header) und Playwright-E2E (`10f71cf`, `d6caf2e`). Der Read-Token `CONTRACTS_READ_TOKEN` für `sdlc-contracts` funktioniert.
- [x] **Incident-Feedback (WS-10)** committet: `incident.closed`-Webhook, `V30`, Threat-Model-Check (`ad9aa80`).
- [x] **`SkillVersionService`** aus `SkillCatalogService` ausgelagert (`13a4613`).
- [x] Alle früheren Arbeits-Branches (`chore/update-deps-java25-boot42`, `hardening/fail-closed-security-and-docs`) sind in `main`; der Worktree `company-mcp-verify` ist entfernt.

**03.12.2026:**
- [x] **Java 25, Spring Boot 4.2.0, Spring AI 2.1.0, Angular 22.3, Nx 24.1** (`515f70a`), `npm audit` 0 Vulnerabilities.
- [x] **Content-Security-Policy** für das Portal, **OTLP-Export** in Compose standardmäßig aus (`84cb18e`).
- [x] **Audit-Hash-Kette getestet**, stille Fehlerpfade loggen jetzt, `SkillCatalogService` in Social/Search/File-Services aufgeteilt.

**02.12.2026:**
- [x] **Default-deny** (`anyRequest().denyAll()`), **unbekannte Datenklassifikation → `RESTRICTED`**, Postgres im Compose nur auf Loopback, YAML-Guard-Test gegen doppelte Schlüssel, Raw-SQL ohne Injection-Befund.

**29.11.2026:**
- [x] **Gateway-Alias `test`** nur mit `gateway.test-mode.enabled=true` und außerhalb von `prod`, `production`, `kubernetes` (`427e881`).

**Bis 16.11.2026 (Konsolidierung & Härtung):**
- [x] Module aus `company-skill-path` und `KANON` integriert, RLS (`ENABLE + FORCE`) auf allen konsolidierten Tabellen (`V24`–`V25`), interne Katalog-Synchronisation, Regelvorschlags-Triage, CSRF für Browser-Sessions, proxy-sicheres Rate-Limiting, native `pgvector`-Suche, SSE-Reconnect, zweistufige Bestätigung destruktiver Aktionen, mandantenspezifische Service-Tokens (V27).

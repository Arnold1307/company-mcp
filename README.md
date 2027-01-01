# TPR-Plattform (company-mcp)

Zentraler MCP-Server mit einheitlichem Web-Portal für **T**ools, **P**rompts, **R**esources und **Skills** (`company-mcp` + konsolidierte Governance-, Katalog-, Discovery-, Eval-Lab- und KI-Routing-Funktionen). Unternehmen, Projekte/Teams und einzelne Personen pflegen ihre Agenten-Bausteine an einer zentralen Stelle; jeder Agent bekommt über MCP genau den wirksamen Satz (Vorrang USER > PROJECT > TENANT).

**Stand 01.01.2027:** Konsolidierung in **eine** Full-Stack-Anwendung abgeschlossen (`backend/` auf Java 25 + Spring Boot 4.2.1 + Spring AI 2.1.1 + PostgreSQL 16/pgvector, Flyway V1–V37, `frontend/` auf Angular 22.3 + Nx 24.1). Der SDLC-Ereignisspeicher nutzt `sdlc-contracts` 2.2.0 (öffentlich seit 22.12.2026; CI-Fallback auf `github.token` für Dependabot-PRs). Gehärtete Defaults: `Secure`/`SameSite=Lax`-Cookies (im lokalen HTTP-Compose `COMPANY_MCP_SECURE_COOKIES=false`, in `compose.prod.yml` erzwungen `true`), HSTS in Nginx, `application-prod.yml` (Swagger/API-Docs in `prod` aus), Loopback-Compose-Ports und `ProductionSecurityValidator`.
Zusätzlich integriert:
- **Governed Skill Catalog & Detail** (`/admin/skills`, `/admin/skills/:name`): Suche, Facetten, Verifizierung, Likes/Comments/Ratings, Versionen, Dateien, Scope-Overrides und direkte MCP-Aktivierung
- **Personal Skills Workbench** (`/admin/my-skills`): Persönliche Skills (YAML-Frontmatter + Markdown), KI-Draft-Studio (SSE-Streaming), Eval-Check, Live-Lint/Validierung und Veröffentlichung im Team über eine Einreichung
- **Repository Discovery** (`/admin/discover`): Git-Repository-Analyse mit `SKILL.md`-Vorschau; der Import in gemeinsame Bereiche erzeugt eine Einreichung
- **Eval Lab** (`/admin/evals`): A/B-Benchmark von Skill-Varianten gegen mehrere Modelle & Testfälle inklusive gespeicherter Lauf-Historie
- **Rule Proposals & Submissions** (`/admin/proposals`, `/admin/submissions`): Review-Queue für aus Events vorgeschlagene Regeln, Freigabe-Pipeline (`DRAFT` → `CHECKING` → `IN_REVIEW` → `APPROVED` → `MERGED`) mit Freigabe durch eine zweite Person und automatische `tpr_item`-/MCP-Synchronisation (plus optionale GitLab-MR-Simulation/Integration)
- **Installationen & Benachrichtigungen** (`/admin/installations`, `/admin/notifications`): Scope-Installationen + Live-SSE-Benachrichtigungen in der Navbar
- **AI- & Audit-Ops** (`/admin/ai-governance`, ADMIN): Dynamische KI-Routen je Zweck (`draft`, `review`, `semver`, `embedding`, `eval`, `chat`), Data-Boundary/Budget-Leitplanken, Team-/Kategorie-Verwaltung sowie Manipulationserkennung über SHA-256-Hash-Chain (`AuditEvent`)

## Contributor overview

Für Onboarding siehe [INTRODUCTION.md](INTRODUCTION.md). Das Diagramm zeigt
Portal, MCP-Endpunkt, Backend-Module und Mandanten-Datenhaltung:
[Architekturübersicht](docs/overview.svg).

![Angemeldetes company-mcp-Portal als Alice Admin mit lokalen Demo-Daten](docs/screenshots/ui.png)

*Die Aufnahme zeigt das angemeldete Portal, keine Login-Seite. Konten und
Testdaten: [Lokale Demo](docs/local-demo.md). Demo-Dienste nicht oeffentlich exponieren.*

## Basisfunktionen (company-mcp)

- MCP-Server (Spring AI 2.1.1) mit den Meta-Tools `skill_search` und `load_skill` sowie dynamischer Projekt-/Scope-Auflösung (`/mcp/t/{tenantSlug}/p/{projectSlug}`)
- Katalog für Items und Versionen mit Lebenszyklus `DRAFT` → `PUBLISHED` → `DEPRECATED` → `ARCHIVED`, Versionsvergleich (Diff), Export und Import als Bundle, Paginierung
- Abos (Opt-in/Opt-out) je Person, Auflösung des wirksamen Satzes mit Vorschau im Portal
- Hybride Suche (`pgvector/pgvector:pg16` + PostgreSQL-Volltext `tsvector`)
- Mandantentrennung per PostgreSQL Row-Level Security (`ENABLE` + `FORCE ROW LEVEL SECURITY`, non-superuser `tpr_app`), RBAC je Projekt, Optimistic Locking
- Anmeldung per Personal Access Token (`Authorization: Bearer ccr_...`) oder Entra ID OIDC (die `tenant.id` muss der Entra-Mandanten-ID `tid` entsprechen); Demo-Konten Alice (Admin), Bob (Editor), Carol (Viewer)
- KI-Gateway `/llm/v1` mit Ledger, Euro-Budget, Rate-Limit und Fallback sowie Ereignisspeicher `POST /api/v1/events` (`sdlc-event/v1`), Einzelereignis-Lesepfad und mandantengebundenem Feed `GET /api/v1/events`. Der Feed verwendet Cursor, Filter und tenant-scoped Tokens mit den Scopes `events.read`/`events.read.all`. Der Alias `test` liefert vorbereitete Antworten nur bei `gateway.test-mode.enabled=true` und nie in `prod`, `production` oder `kubernetes`. Die Dateien liegen auf der Test-Classpath, nicht im Laufzeit-Jar.
- Nutzungsdaten, DORA-/Review-Metriken, Analytics-Dashboard & Modell-Register (`tpr_model_approval`). Katalog-Sync (`POST /api/v1/catalog/sync`, `POST /api/v1/items/sync-from-kanon`), Kostenmeldung (`POST /api/v1/analytics/kosten`) und Modell-Vergleich (`/api/v1/models/comparisons`) nutzen `COMPANY_MCP_SERVICE_TOKEN` im Header `X-Company-Mcp-Token`.

## Schnellstart

```bash
cp .env.example .env             # einmalig: lokale Zugangsdaten & Ports (standardmäßig an 127.0.0.1 gebunden)
docker compose up -d --build     # postgres (pgvector:pg16), backend:8080, portal:4200
```

Für produktiven Betrieb mit automatischem HTTPS (`SPRING_PROFILES_ACTIVE=prod`, Swagger aus, Secure-Cookies erzwungen) siehe `env-prod.example` sowie das VPS-Runbook in [`sdlc-plattform/deploy/vps/README.md`](../sdlc-plattform/deploy/vps/README.md).

Der Standard aktiviert das Profil `standalone`; die Plattform läuft mit ihrer
eigenen Datenbank und ohne Incident-Weiterleitung an Schwesteranwendungen.
Für integrierte Incident-Weiterleitung `COMPANY_MCP_SPRING_PROFILES=integrated`
und die Ziel-URLs sowie Tokens für ai-learning und SpecLab setzen.

Portal: `http://localhost:4200` (Demo-Login).
Swagger UI: `http://localhost:4200/swagger-ui.html` (oder `http://localhost:8080/swagger-ui.html`).
Die lokalen Ein-Klick-Konten und Seed-Projekte sind in
[docs/local-demo.md](docs/local-demo.md) beschrieben.

### Lokale Tests

```powershell
# Backend (Unit- & Integrationstests gegen Testcontainers pgvector/pg16)
cd backend
.\mvnw.cmd test

# Frontend Unit-Tests, Lint & Production-Build (Windows: kurzen NX_SOCKET_DIR setzen)
cd frontend
$env:NX_DAEMON="false"; $env:NX_SOCKET_DIR="C:\temp\nx"; npm run lint; npx nx run-many --target=test --all; npm run build

# Playwright End-to-End-Tests gegen den laufenden Docker-Stack (:4200 / :8080)
docker compose up -d --build
cd frontend
npx playwright test
docker compose down -v
```

> **CI-/Prüfhinweis:** GitHub-CI auf `main` am 01.01.2027 grün ([Lauf 53168303702](https://github.com/Arnold1307/company-mcp/actions/runs/53168303702), Commit `81c0884`): Backend **637 Tests** (0 Fehler, 3 übersprungen), `data-init` **3/3**, Playwright **8/8**, dazu Frontend-Job und Trivy-Scan.
> **Fachregeln als Verträge (31.12.2026):** Qualitätsbewertung ([`QualityScoreContract`](backend/src/main/java/de/papplic/ccr/governance/QualityScoreContract.java)) und Freigaberichtlinien inkl. Vier-Augen-Prinzip ([`ApprovalPolicyContract`](backend/src/main/java/de/papplic/ccr/governance/ApprovalPolicyContract.java)) werden mit [Rulewright 0.5.0](backend/libs/README.md) gegen die Implementierungen geprüft. Akzeptanzberichte entstehen in `backend/target/contracts/`.

## Sicherheits-Defaults

- Endpunkte außerhalb von `/api/**` sind standardmäßig gesperrt (Default-deny in `SecurityConfig`). Öffentlich sind nur Health-Probe, `/llm/**` (mit eigener Service-Token-Prüfung) und `/error`. `/actuator/prometheus` verlangt den globalen Service-Token oder `ADMIN`/`PLATFORM_ADMIN`.
- Neue Skills für gemeinsame Bereiche (`COMPANY`, `PROJECT`) brauchen die Freigabe einer zweiten Person. Direkt veröffentlicht wird nur im eigenen persönlichen Bereich. Jedes erneute Einreichen verwirft frühere Freigaben, und wer die Dateien zuletzt geschrieben hat, kann sie nicht freigeben.
- **Ausnahme:** Die technische Registry (`/admin/items`, `PUT /api/v1/items/{itemId}/versions/{versionId}/publish`) kennt keine zweite Person. Admins und Projekt-Editoren veröffentlichen dort allein.
- Unbekannte Datenklassifikationen werden als `RESTRICTED` behandelt.
- Session- und XSRF-Cookies setzen `Secure` und `SameSite=Lax` (`COMPANY_MCP_SECURE_COOKIES=true` als Anwendungs-Default; im lokalen HTTP-`docker-compose.yml` auf `false`, in `compose.prod.yml` und `prod`-Profil erzwungen `true`); im Profil `prod` sind Swagger/OpenAPI deaktiviert und `ProductionSecurityValidator` verhindert den Start mit Default-Zugangsdaten.
- Das Portal (nginx) setzt `Strict-Transport-Security` (HSTS) und eine `Content-Security-Policy` für die SPA-Auslieferung (`script-src 'self'`, kein Inline-Skript). Backend-Routen sind davon ausgenommen, damit Swagger UI lokal funktioniert. Der Admin-Build nutzt `inlineCritical: false`, damit Angular kein Inline-Skript erzeugt.
- Die Compose-Datei schaltet den OTLP-Export aus, weil kein Collector im Stack läuft (`OTEL_*_EXPORT_ENABLED=false` als Standard).

## Archivierte Vorgänger-Repositories

Die folgenden Projekte wurden vollständig in `company-mcp` konsolidiert und auf GitHub als `ARCHIVED` (Read-Only) markiert:
- [`Arnold1307/company-skill-path`](https://github.com/Arnold1307/company-skill-path)
- [`Arnold1307/KANON`](https://github.com/Arnold1307/KANON)

Lokale Klone dieser Repositories sind nicht mehr vorhanden. Der Stand bleibt auf GitHub erhalten.

## Doku

- `project.md` – Überblick, Architektur-Layer, vollständige REST-API-Referenz, MCP-Server, Datenbank & Frontend-Routen
- `CLAUDE.md` – Arbeitsanleitung für Agenten, Architektur, Security-Policies & Tests
- `WORKFLOW.md` – End-to-End-Abläufe (Skill-Lifecycle, Regelvorschlag-Triage, TPR-Items, Modell-/Kosten-Governance)
- `USE-CASE.md` – Anwendungsfälle nach Rolle (UC-1 bis UC-8)
- `CHANGELOG.md` / `TODO.md` – Änderungsprotokoll & Roadmap
- `docs/superpowers/` – Historische Specs und Pläne

## Mitwirken und Sicherheit

- **`main` ist geschützt.** Nur der Inhaber `Arnold1307` kann dort pushen oder Pull Requests mergen. Force-Push und Löschen von `main` sind für alle gesperrt.
- **Änderungen von anderen** laufen über einen eigenen Branch oder Fork und einen Pull Request. Zuständig für das Review ist laut [CODEOWNERS](.github/CODEOWNERS) der Inhaber.
- **Keine Geheimnisse ins Repo.** `.env`-Dateien und private Schlüssel sind per `.gitignore` ausgeschlossen; Secret Scanning mit Push Protection ist eingeschaltet.
- **Sicherheitslücken** bitte vertraulich melden: [SECURITY.md](SECURITY.md).

## Engineering-Leitfaden und Agenten

- [Engineering- und Spezifikationsleitfaden](docs/engineering-guide.md)
- [Agent-Anweisungen](AGENTS.md)
- [Skills](.agents/skills/) und [Agents](.agents/agents/)

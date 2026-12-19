# company-mcp — Einstieg für neue Mitwirkende

company-mcp ist eine mandantenfähige Plattform für Tools, Prompts, Resources
und governed Skills. Sie verbindet ein Admin-Portal und Autorenwerkzeuge mit
einem MCP-Server, der den wirksamen Satz nach Scope auflöst
(USER > PROJECT > TENANT). Veröffentlichungen laufen durch Qualitätsprüfung,
Vier-Augen-Freigabe und Release-Gates.

## Status und Funktionen

Die Konsolidierung der früheren company-skill-path- und KANON-Funktionen ist
abgeschlossen; Stage 2 bleibt aktiv. Zum Funktionsumfang gehören der klassische
TPR-Katalog, Skill-Katalog und Personal Workbench, Discovery, A/B-Eval-Lab,
Submissions/Governance, Regelvorschläge, Installationen, Benachrichtigungen
sowie KI-Routen, Kostenbudgets und Audit-Chain. Details und aktuelle
Einschränkungen stehen in [project.md](project.md), [CLAUDE.md](CLAUDE.md)
und [TODO.md](TODO.md).

## Architektur

Browser → Angular-Portal hinter nginx → Spring-Boot-Monolith und PostgreSQL
mit pgvector. Der Backend-Dienst stellt REST, MCP-HTTP-Transport und ein
OpenAI-/Anthropic-kompatibles LLM-Gateway bereit. RLS und RBAC sichern den
Mandanten-/Projektkontext; MCP-Auflösung priorisiert USER vor PROJECT vor
TENANT. Event-, Governance- und Release-Module verarbeiten Vorschläge und
veröffentlichte Skill-Versionen.

![Angemeldetes company-mcp-Portal als Alice Admin mit lokalen Demo-Daten](docs/screenshots/ui.png)

Lokale Demo-Konten und Seed-Daten: [docs/local-demo.md](docs/local-demo.md).

[Architekturübersicht](docs/overview.svg) ·
[Projektüberblick und API-Index](project.md) ·
[Anwendungsfälle](USE-CASE.md) ·
[Abläufe](WORKFLOW.md).

## Lokal starten und konfigurieren

Voraussetzungen: Java 25, Node 24, Maven-Wrapper und Docker Compose.
Empfohlener lokaler Start im Repository-Root:

```bash
docker compose up -d --build
```

Portal: `http://localhost:4200`; lokale Docker-Konfiguration stellt Demo-Login
bereit. Backend und PostgreSQL sind auf `:8080` und `:5432` erreichbar.
Entwicklungsdefaults in Compose sind ausschließlich lokal und dürfen nicht
nach außen exponiert werden. Konfigurationsvariablen stehen in
`docker-compose.yml`; Service-Token, KI-Schlüssel und Datenbankpasswörter
über Environment/Secrets setzen. Keine Secrets in Repo-Dateien eintragen.
Für lokale Entwicklung und Authentifizierungsvarianten siehe
[CLAUDE.md](CLAUDE.md#quick-start).

## Tests

Backend (im Verzeichnis `backend/`):

```powershell
.\mvnw.cmd test
```

Frontend (im Verzeichnis `frontend/`; unter Windows setzt die README die
NX-Variablen vor dem Lauf):

```powershell
$env:NX_DAEMON="false"; $env:NX_SOCKET_DIR="C:\temp\nx"; npm run lint; npx nx run-many --target=test --all; npm run build
```

Playwright-E2E läuft gegen den gestarteten Docker-Stack mit
`npx playwright test` aus `frontend/`. Diese Suite kann `docker compose down -v`
zurücksetzen; vorherige lokale DB-Daten daher sichern.

## Weiterführende Dokumentation

Beginne mit [README.md](README.md) für Quick Start und Sicherheitsdefaults.
Für APIs, MCP-Transport, Datenmodell und Frontend-Routen siehe
[project.md](project.md); Agent-Regeln und vollständige Testhinweise stehen in
[CLAUDE.md](CLAUDE.md). Änderungen und offene Aufgaben:
[CHANGELOG.md](CHANGELOG.md) und [TODO.md](TODO.md).

## Engineering-Leitfaden und Agenten

- [Engineering- und Spezifikationsleitfaden](docs/engineering-guide.md)
- [Agent-Anweisungen](AGENTS.md)
- [Skills](.agents/skills/) und [Agents](.agents/agents/)

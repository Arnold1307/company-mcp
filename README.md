# TPR-Plattform (company-mcp)

Zentraler MCP-Server mit Web-Portal für **T**ools, **P**rompts und **R**esources. Unternehmen, Projekte und einzelne Personen pflegen ihre Agenten-Bausteine an einer Stelle; jeder Agent bekommt über MCP genau den Satz, der für ihn gilt (Vorrang USER > PROJECT > TENANT).

**Stand 26.10.2026:** Stufe 1 fertig, Stufe 2 in Arbeit. Spring Boot 4.1.2, Angular 22. Tests: Backend 166, Frontend 201 grün (Stand 25.10.).

## Funktionen

- MCP-Server (Spring AI 2.0.2) mit den Meta-Tools `skill_search` und `load_skill`
- Katalog für Items und Versionen mit Lebenszyklus DRAFT → PUBLISHED → DEPRECATED → ARCHIVED, Versionsvergleich (Diff), Export und Import als Bundle, Paginierung
- Abos (Opt-in/Opt-out) je Person, Auflösung des wirksamen Satzes mit Vorschau im Portal
- Hybride Suche (pgvector + Volltext)
- Mandantentrennung per PostgreSQL Row-Level Security, RBAC je Projekt, Optimistic Locking
- Anmeldung per Personal Access Token oder OAuth2; Demo-Konten Alice (Admin), Bob (Editor), Carol (Viewer)
- Nutzungsdaten und Analytics-Dashboard; Rate-Limits auf Token- und MCP-Endpunkten. `GET /api/v1/analytics/kosten` zeigt die Summe gemeldeter Kosten je Ticket oder Agentenlauf (`laufRef`); `POST` nimmt `laufRef` und `costEur` entgegen und ruft kein Modell auf.

Katalog-Sync (`POST /api/v1/catalog/sync`, `POST /api/v1/items/sync-from-kanon`) und die Vergleichsliste (`POST` und `GET /api/v1/models/comparisons`) verlangen `COMPANY_MCP_SERVICE_TOKEN` im Header `X-Company-Mcp-Token`. Fehlt der Wert oder passt der Header nicht, ist die Antwort 401 und der Fachservice wird nicht aufgerufen. `GET /api/v1/models/approved` und `GET /api/v1/models/check` bleiben ohne dieses Token. In `application.yml` steht nur der leere Platzhalter.

## Schnellstart

```bash
docker compose up -d --build     # postgres:5432, backend:8080, portal:4200
```

Portal: http://localhost:4200 (Demo-Login). Lokale Entwicklung ohne Docker-Stack: siehe `project.md`.

## Doku

- `project.md` – Überblick, REST-API, MCP-Server, Datenbank, Frontend-Routen
- `CLAUDE.md` – Arbeitsanleitung für Agenten, letzte Änderungen, Architektur, Tests
- `docs/superpowers/` – Specs und Pläne, u. a. der Verbesserungsplan vom 24.10.2026
- `TODO.md` – offene Punkte aus der SDLC-Projektübersicht

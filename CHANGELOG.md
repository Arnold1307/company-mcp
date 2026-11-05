# Changelog

Format nach [Keep a Changelog](https://keepachangelog.com/de/1.1.0/). Kein Release-Tag; die Einträge folgen der Git-Historie. Testbasis laut README am 05.11.2026: Backend 269, Frontend 228.

## [Unreleased]

### Added
- Modell-Registry je Mandant in der Datenbank (`tpr_model_approval`, V14, RLS). Pflege über `PUT /api/v1/models/registry` (ADMIN) (5. November).
- Vergleichsprotokoll je Mandant (V15). Es speichert nur Kennzahlen, keine Prompts oder Ausgaben (5. November).
- Run-Ledger mit Modell-Herkunft; Kostenmeldung je Lauf über `POST /api/v1/analytics/kosten` mit Dienst-Token. Auswertung für ADMIN über `GET /api/v1/analytics/kosten` und `/laeufe` (5. November).
- Governance-Seite `/admin/governance` für Modell-Register und Lauf-Protokoll (ADMIN) (5. November).

### Changed
- Katalog-Sync, Kostenmeldung und Vergleichsliste verlangen `COMPANY_MCP_SERVICE_TOKEN` im Header `X-Company-Mcp-Token`. Ohne gültigen Wert antwortet der Dienst mit 401 (4. November).
- Sicherheitsauflagen SEC-1 bis SEC-5 durchgesetzt (5. November).

### Known limits
- Regressionsläufe bei Modell- und Skill-Wechsel sind nicht eingerichtet.
- Das Vergleichslog ist im Frontend bewusst nicht sichtbar, weil sein Endpunkt das Dienst-Token braucht.
- Klärung offen, ob Team-Regeln an den Prüfstand ausgeliefert werden.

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

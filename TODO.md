# TODO – TPR-Platform (company-mcp)

Quelle: `C:\Develop\SDLC\Projektuebersicht.docx`, Kapitel 8 und 9. Die Nummern entsprechen der Reihenfolge aus Abschnitt 9.3 (1 = zuerst). Die Einordnung ist eine Einschätzung.

## 1. Befund-Rückkanal und Team-Regeln

- [ ] Klären, ob company-mcp die Team-Regeln auch an den Prüfstand ausliefert. Das Dokument ist hier offen.

## 4. Gemeinsame Agenten-Evaluation und Kostensicht

- [ ] Regressionsläufe bei Modell- und Skill-Wechsel auf Basis der Nutzungsdaten einrichten. Ein Vergleichsdatensatz wird nur nach Freigabe durch das Modellregister gespeichert. Es wird kein Modelllauf ausgeführt. Das Vergleichslog ist persistent (V15), wird aber nicht im Frontend angezeigt.
- [x] Kosten pro Ticket oder Agentenlauf in der Nutzungsstatistik sichtbar machen. `GET /api/v1/analytics/kosten` (nur ADMIN) summiert gemeldete Beträge je `laufRef`. `GET /api/v1/analytics/laeufe` zeigt einzelne Läufe mit Skill-Hash, Modell und Datenklasse. Es wird kein Modell aufgerufen.
- [x] Modell-Register anlegen: mandantenspezifisch in der Datenbank (V14, RLS), Pflege über `PUT /api/v1/models/registry` (ADMIN). Die MCP-Prüfpfade und das Kostenmelden nutzen den Mandanten.
- [x] Vergleichslog persistent und mandantenspezifisch (V15, RLS). Es werden nur Kennzahlen gespeichert.
- [x] Frontend-Seite `/admin/governance` für Modell-Register und Lauf-Protokoll (ADMIN). Das Vergleichslog fehlt absichtlich im Frontend, weil sein Endpunkt das Dienst-Token braucht und dieses nicht in den Browser gehört.

## 5. Katalog- und Tool-Synchronisation

- [x] Sync-Receiver-Endpunkte (`POST /api/v1/catalog/sync` und `POST /api/v1/items/sync-from-kanon`) implementiert: Empfängt freigegebene Skills aus KANON und trägt diese als TPR-Item (`ItemType.RESOURCE`, `ContentType.SKILL_MARKDOWN`) mit Scope TENANT oder PROJECT in den Katalog ein, inklusive automatischer Veröffentlichung (`Lifecycle.PUBLISHED`), Deprecation vorheriger Versionen und RLS/TenantContext-Aktivierung. Vollständig getestet mit Unit- und WebTestClient-Integrationstests.
- Katalog-Sync und Vergleichsliste verlangen COMPANY_MCP_SERVICE_TOKEN.

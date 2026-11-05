# TODO – TPR-Platform (company-mcp)

Quelle: `C:\Develop\SDLC\Projektuebersicht.docx`, Kapitel 8 und 9. Die Nummern entsprechen der Reihenfolge aus Abschnitt 9.3 (1 = zuerst). Die Einordnung ist eine Einschätzung.

## 1. Befund-Rückkanal und Team-Regeln

- [ ] Klären, ob company-mcp die Team-Regeln auch an den Prüfstand ausliefert. Das Dokument ist hier offen.

## 4. Gemeinsame Agenten-Evaluation und Kostensicht

- [ ] Regressionsläufe bei Modell- und Skill-Wechsel auf Basis der Nutzungsdaten einrichten. Ein Vergleichsdatensatz wird nur nach Freigabe durch das Modellregister gespeichert. Es wird kein Modelllauf ausgeführt. Das Vergleichslog liegt nur im Speicher und übersteht keinen Neustart.
- [x] Kosten pro Ticket oder Agentenlauf in der Nutzungsstatistik sichtbar machen. `GET /api/v1/analytics/kosten` (nur ADMIN) summiert gemeldete Beträge je `laufRef`. `GET /api/v1/analytics/laeufe` zeigt einzelne Läufe mit Skill-Hash, Modell und Datenklasse. Es wird kein Modell aufgerufen.
- [ ] Modell-Register anlegen: Derzeit In-Memory und fest im Code, ohne Mandantenbezug und ohne Pflege über API. Persistenz (Flyway, RLS) und Admin-API stehen aus. Die Prüfung beim Kostenmelden nutzt den Stand im Code.

## 5. Katalog- und Tool-Synchronisation

- [x] Sync-Receiver-Endpunkte (`POST /api/v1/catalog/sync` und `POST /api/v1/items/sync-from-kanon`) implementiert: Empfängt freigegebene Skills aus KANON und trägt diese als TPR-Item (`ItemType.RESOURCE`, `ContentType.SKILL_MARKDOWN`) mit Scope TENANT oder PROJECT in den Katalog ein, inklusive automatischer Veröffentlichung (`Lifecycle.PUBLISHED`), Deprecation vorheriger Versionen und RLS/TenantContext-Aktivierung. Vollständig getestet mit Unit- und WebTestClient-Integrationstests.
- Katalog-Sync und Vergleichsliste verlangen COMPANY_MCP_SERVICE_TOKEN.

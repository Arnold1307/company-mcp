# Anwendungsfälle – company-mcp (TPR-Plattform)

company-mcp verwaltet Tools, Prompts und Ressourcen für Agenten. Jeder Agent bekommt über MCP genau den Satz, der für ihn gilt; die Auflösung folgt der Reihenfolge USER > PROJECT > TENANT.

## UC-1: Agent findet und lädt einen Skill

**Akteur:** Agent (z. B. Claude Code) über MCP.
**Ablauf:** `skill_search` liefert passende Einträge im wirksamen Satz → `load_skill` lädt den Inhalt.
**Ergebnis:** Der Agent arbeitet mit dem Skill, den sein Projekt und seine Rolle sehen dürfen.
**Grenze:** Mandantentrennung per Row-Level Security; Rate-Limits gelten.

## UC-2: Projekt richtet sein Agenten-Set ein

**Akteur:** Projekt-Admin.
**Ablauf:** Abos setzen (opt-in/opt-out) → Vorschau des wirksamen Satzes im Portal prüfen.
**Ergebnis:** Klar sichtbar, welche Bausteine ein Agent im Projekt bekommt.

## UC-3: Katalog pflegen

**Akteur:** Editor, Admin.
**Ablauf:** Item anlegen → Version als DRAFT → veröffentlichen (PUBLISHED) → später DEPRECATED oder ARCHIVED. Versionen vergleichen (Diff).
**Ergebnis:** Versionierter Katalog mit Lebenszyklus.
**Grenze:** Optimistic Locking verhindert stille Überschreibungen.

## UC-4: Freigegebene Skills aus KANON übernehmen

**Akteur:** System (KANON-Sync), Dienst-Token.
**Ablauf:** KANON meldet eine veröffentlichte Version → `POST /api/v1/items/sync-from-kanon` oder `POST /api/v1/catalog/sync` übernimmt sie als TPR-Item (Scope TENANT oder PROJECT). Pflichtfeld `sha256`; eine veröffentlichte Version mit anderem Inhalt gibt 409.
**Ergebnis:** Skill im Katalog, nachvollziehbar mit Prüfsumme.

## UC-5: Modell für eine Datenklasse freigeben

**Akteur:** Admin.
**Ablauf:** Modelle je Datenklasse im Register pflegen (`PUT /api/v1/models/registry`). Lesen mit Anmeldung über `/api/v1/models/approved` und `/check`.
**Ergebnis:** Fehlt ein Eintrag, gilt das Modell als nicht freigegeben.

## UC-6: Kosten je Lauf melden und auswerten

**Akteur:** Fachservice mit Dienst-Token; Auswertung durch Admin.
**Ablauf:** Service meldet `tenantId`, `laufRef`, `costEur`, optional `skillHash`, `modelId`, `dataClassification` (`POST /api/v1/analytics/kosten`). Admin wertet Summen je `laufRef` oder einzelne Läufe aus.
**Ergebnis:** Kosten je Ticket oder Agentenlauf.
**Grenze:** company-mcp ruft selbst kein Modell auf.

## UC-7: Vergleiche von Modellen speichern

**Akteur:** Fachservice mit Dienst-Token.
**Ablauf:** Vergleich mit Kennzahlen melden (`POST /api/v1/models/comparisons`). Speicherung nur, wenn das Register das Modell für die Datenklasse freigibt.
**Ergebnis:** Persistentes Vergleichslog je Mandant, ohne Prompt- oder Ausgabeinhalte.

## UC-8: Bundle-Export und -Import

**Akteur:** Admin.
**Ablauf:** Items als Bundle exportieren, in eine andere Umgebung importieren.
**Ergebnis:** Übertragbare Katalogstände.

## Nicht im Umfang

- Regressionsläufe bei Modell- oder Skill-Wechsel (offen, siehe `TODO.md`).
- Anzeige des Vergleichslogs im Portal.

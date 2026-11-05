# company-mcp: Fachliche Analyse, Security-Audit & Feature-Roadmap

**Datum:** 2026-11-05  
**Projekt:** TPR Platform (`company-mcp`)  
**Status:** In Review / Umsetzung  

---

## 1. Fachlichkeit & Ziel des Projekts

### 1.1 Kernziel
`company-mcp` dient als **unternehmensweites MCP-Registry- & Governance-Gateway** (Model Context Protocol) für KI-Assistenten und autonome Entwickler-Agenten (z. B. Cursor, Claude Desktop, Windsurf, hauseigene KANON-Agenten).

Die Plattform verwaltet drei fundamentale MCP-Typen:
1. **Tools:** Strukturierte Werkzeugdefinitionen mit JSON-Schema für Funktionsaufrufe.
2. **Prompts:** Standardisierte Prompt-Templates mit Parameterersetzung für konsistente System- und Task-Instruktionen.
3. **Resources:** Statische oder dynamische Wissensbestände (Styleguides, Architekturrichtlinien, API-Schemata, Dokumentation).

### 1.2 Multi-Scope Auflösungshierarchie (`USER > PROJECT > TENANT`)
- **TENANT:** Mandantenweite Basis-Konfiguration (z. B. unternehmensweite Coding-Standards, globale Sicherheits-Tools).
- **PROJECT:** Projektspezifische Erweiterungen und Konfigurationen (z. B. `demo-shop`, projekteigene Deployment-Prompts).
- **USER:** Individuelle Anpassungen des Entwicklers.
- **Auflösung (Precedence):** Bei identischem Item-Namen überschreibt der spezifischere Scope den allgemeineren (`USER` gewinnt vor `PROJECT` gewinnt vor `TENANT`). Dies ermöglicht Teams maximale Flexibilität, ohne globale Defaults zu zerstören.

### 1.3 Mandantentrennung & Zero-Trust Sicherheit
- **PostgreSQL Row-Level Security (RLS):** Strikt erzwungen (`FORCE RLS`) auf allen mandantenbezogenen Tabellen über den unprivilegierten DB-User `tpr_app`.
- **RBAC & PAT:** Rollen `ADMIN`, `EDITOR`, `VIEWER` auf Mandanten- und Projektebene. Authentifizierung über OIDC (Entra ID) und gehashte Personal Access Tokens (PAT).

---

## 2. Status Quo: Backend & Frontend

### 2.1 Backend (Spring Boot 4.1.2 + Spring AI 2.0.2 + WebFlux)
- **Erledigt:**
  - Native MCP-Endpunkte (SSE / Streamable HTTP) mit Tools `skill_search`, `load_skill` und Prompt/Resource-Mapping.
  - Granulare REST-APIs für Items, Versionen, Nutzer, Rollen, Projekte und Tokens.
  - External Sync Schnittstelle (`/api/v1/catalog/sync` und `/api/v1/items/sync-from-kanon`) gesichert über `COMPANY_MCP_SERVICE_TOKEN`.
  - Lauf- & Ticketkosten-Erfassung (`/api/v1/analytics/kosten`, DDL `V12__run_cost.sql`, RLS-isoliert).
  - Vektor- & Volltextsuche mit pgvector und PostgreSQL FTS.
  - Testabdeckung: 254 Tests grün (Unit-, Integration- und RLS-Tests).
- **Lücken / Verbesserungspotenziale:**
  - Security-Härtung beim externen Sync (SEC-1 bis SEC-5).
  - Modell-Register nur als In-Memory-Stand im Code: Freigaben sind fest einprogrammiert, nicht mandantenspezifisch, nicht über API oder UI pflegbar und beim Neustart auf den Code-Stand zurückgesetzt (siehe Meilenstein 2).
  - Fehlende RBAC-Einschränkung beim Reporting von Ticketkosten.

### 2.2 Frontend (Angular 22 + Nx 24)
- **Erledigt:**
  - Responsive Admin-Oberfläche (`apps/admin`) mit Navigation, Scope-Filtern und Rollensteuerung.
  - MCP Item-Katalog, Detailansicht, Versionierungs- und Veröffentlichungs-Workflow (`DRAFT` → `PUBLISHED`).
  - 1-Click Konfigurationsexport für Cursor (`mcpServers`) und Claude Desktop.
  - Benutzer-, Projekt- und Token-Verwaltung.
  - Testabdeckung: 228 Tests grün across 5 Nx-Libs/Apps, Build sauber (~350 kB Initial Bundle).
- **Lücken / Usability-Potenziale:**
  - Das Dashboard zeigt bisher nur Nutzerdaten/Rollen; das **neue Kosten-Feature** (`/api/v1/analytics/kosten`) ist noch nicht visuell eingebunden.
  - Es fehlt ein **interaktiver MCP-Playground / Simulator** (Entwickler können Prompts und Tools vor der Aktivierung im Agenten nicht direkt im Portal ausprobieren).
  - Kein visueller Versionen-Vergleich (Diff zwischen `DRAFT` und `PUBLISHED`).

---

## 3. Security Audit: Befunde & Behebungsplan (SEC-1 bis SEC-5)

In [`SecurityFindingsIntegrationTest.java`](file:///C:/Develop/SDLC/company-mcp/backend/src/test/java/de/papplic/ccr/portal/SecurityFindingsIntegrationTest.java) wurden die folgenden 5 zentralen Befunde als Reproduktionstests hinterlegt. **Stand 05.11.2026 (uncommitted):** SEC-1, SEC-2, SEC-3 und SEC-5 sind im Code umgesetzt, die Tests sind aktiv und die Backend-Suite ist grün (254 Tests). SEC-1 ignoriert einen abweichenden Inhalt einer PUBLISHED-Version stillschweigend und antwortet mit 200. Ein Hinweis an den Aufrufer (409) fehlt noch. SEC-2 prüft nur, wenn `sha256` gesendet wird. Ein Pflichtfeld ist noch offen. SEC-4 ist nur teilweise geschlossen (siehe unten).

| ID | Schweregrad | Befund | Maßnahme |
|---|---|---|---|
| **SEC-1** | **Hoch** | **In-Place Mutation veröffentlichter Versionen:** Ein erneuter Sync derselben Version (`1.0.0`) über den KANON-Sync überschreibt den Inhalt einer bereits `PUBLISHED` Version. | `PUBLISHED`-Inhalte müssen unveränderlich (immutable) sein. Bei identischer Versionsnummer mit abweichendem Inhalt muss der Sync ablehnen (409 Conflict) oder eine Folgerevision erzwingen. |
| **SEC-2** | **Hoch** | **Fehlende Prüfsummen-Validierung:** Das Request-Feld `sha256` wird im `KanonSyncRequest` entgegengenommen, aber nicht mit dem berechneten SHA-256-Hash des Inhalts verglichen. | Verifikation von `sha256` im `CatalogSyncService`; bei Diskrepanz HTTP 400 Bad Request. |
| **SEC-3** | **Hoch** | **Fehlendes RBAC bei Kosten-Meldung:** `POST /api/v1/analytics/kosten` prüft nur Authentifizierung, aber keine Mindestrolle (`EDITOR` oder `ADMIN`). | RBAC-Guard: Nur autorisierte Agenten/Nutzer mit Projekt- oder Tenant-Schreibrechten dürfen Kosten erfassen. |
| **SEC-4** | **Mittel** | **Kosten-Transparenz ohne Rollenbeschränkung:** `GET /api/v1/analytics/kosten` lieferte aggregierte Mandantenkosten an Nutzer ohne jede Rolle (z. B. Carol). | Stand: Ohne Rolle gesperrt. **Offene Entscheidung:** Soll die Mandantensicht nur `ADMIN` sehen (Empfehlung) oder jede Rolle? Die Rollen sind `ADMIN`, `EDITOR`, `VIEWER`; `PROJECT_LEAD` existiert nicht. |
| **SEC-5** | **Mittel** | **Unauthentifizierte Modell-Endpunkte:** `/api/v1/models/**` war per `permitAll` konfiguriert. | Schützen der Compliance- und Freigabe-Endpunkte via Authentifizierungstoken. |

---

## 4. Der Unique Selling Proposition (USP) von company-mcp

### Warum company-mcp?
Der Markt für MCP-Server besteht heute fast ausschließlich aus einfachen Wrapper-Skripten (Node.js/Python) für lokale Werkzeuge ohne Governance. In Unternehmen führt dies zu wildwüchsiger "Shadow AI": Entwickler nutzen unkontrollierte Prompts, ungesicherte Tools und sensible Unternehmensdaten fließen unbemerkt in externe LLMs.

### Der USP: **Enterprise AI Context & Guardrail Hub**
1. **Kontext-Governance mit Scoping (`USER > PROJECT > TENANT`):**
   Unternehmensweite Compliance- und Sicherheits-Prompts (z. B. DSGVO-Richtlinien, Lizenzchecks) sind mandantenweit vorgegeben; Projektteams können spezialisierte Tools ergänzen, ohne die Unternehmens-Guardrails auszuhebeln.
2. **Data-Classification & Model-Compliance-Matrix:**
   Welches Modell darf Daten der Vertraulichkeitsstufe *Offen*, *Intern*, *Vertraulich* oder *Streng Geheim* (z. B. DSGVO Art. 9) verarbeiten? Das Modell-Register verhindert Fehlkonfigurationen in Agenten.
3. **FinOps & Run-Cost Attributierung pro Ticket:**
   Ausgaben für LLM-Aufrufe und Agentenläufe werden nicht anonym auf Monatsrechnungen verbucht, sondern pro Jira/GitLab-Ticket (`laufRef`) aggregiert.
4. **Zero-Trust Tool Distribution:**
   Kryptographisch verifizierte, unveränderliche Versionen via KANON-Sync mit automatisiertem RLS-Schutz auf Datenbankebene.

---

## 5. Mehrwert für Benutzer (Developer Experience & FinOps)

1. **Für Software-Entwickler:**
   - 1-Klick Setup: Konfigurationsdatei für Claude Desktop / Cursor kopieren und sofort alle freigegebenen Tools und Prompts des eigenen Projekts im Editor haben.
   - Schnellere Onboarding-Zeiten: Neue Teammitglieder erhalten sofort alle projektspezifischen Architektur-Prompts und Review-Tools.
2. **Für Architekten & Lead-Devs:**
   - Zentrale Aktualisierung: Ein Update eines Firmen-Prompts steht sofort allen Entwicklern zur Verfügung, ohne dass lokale Dateien verteilt werden müssen.
   - Versionierte Freigabe: Testen im Status `DRAFT`, Freigabe als `PUBLISHED`.
3. **Für IT-Sicherheit & Compliance:**
   - Transparenz darüber, welche Prompts und Tools im Unternehmen aktiv im Einsatz sind.
   - Keine Token-Weitergabe an Dritte durch zentrale PATs.
4. **Für Management & Projektleiter:**
   - Genaue Kostenkontrolle je Ticket und Arbeitspaket statt unübersichtlicher Sammelrechnungen.

---

## 6. Plan für das nächste Feature: "Enterprise Governance & FinOps Dashboard"

### Meilenstein 1: Security Hardening (SEC-1 bis SEC-5)
- Unveränderlichkeit von `PUBLISHED`-Versionen erzwingen.
- SHA-256 Checksummenprüfung bei KANON-Sync aktivieren.
- RBAC auf Kosten-Endpunkte anwenden (`ADMIN` / `EDITOR`).
- Schützen der Modell-Endpunkte.

### Meilenstein 2: Modell-Register & Datenklassifikation (TODO.md Punkt 4)
- Definition von Datenklassen: `PUBLIC`, `INTERNAL`, `CONFIDENTIAL`, `RESTRICTED`.
- Freigabe-Tabelle: Welcher Modell-Anbieter / welches Modell ist für welche Datenklasse autorisiert?
- Prüf-Endpunkt `POST /api/v1/models/check` zur Agenten-Validierung.

### Meilenstein 3: Frontend FinOps Widget & Run-Cost Visualisierung
- Integration des `/api/v1/analytics/kosten` Endpunkts in das Admin-Dashboard.
- Balkendiagramm / Tabelle der Top-Tickets nach Kosten (`laufRef`, kumulierte Euro, Event-Anzahl).
- Datumsbereichs-Filter (`from` - `to`).

---

## 7. Umsetzungsstand (05.11.2026)

**Entschieden und umgesetzt**

| Befund | Entscheidung | Stand |
|---|---|---|
| SEC-1 | Abweichender Inhalt einer PUBLISHED-Version → 409. Gleicher Inhalt → No-op (200). | umgesetzt, getestet |
| SEC-2 | `sha256` ist Pflicht und wird gegen den Inhalt geprüft (400 bei Abweichung oder Fehlen). | umgesetzt, getestet |
| SEC-3 | Kosten melden nur mit Dienst-Token (`X-Company-Mcp-Token`). Ein Nutzer-PAT reicht nicht (401). | umgesetzt, getestet |
| SEC-4 | Kostensicht (`GET /analytics/kosten`) nur für ADMIN (403 für EDITOR und VIEWER). | umgesetzt, getestet |
| SEC-5 | `/api/v1/models/**` braucht Authentifizierung. Ausnahme: `/models/comparisons` mit Dienst-Token. | umgesetzt, getestet |

**Governance-Schicht, Scheibe 1 (Lauf-Protokoll)**

- V13 erweitert `tpr_run_cost` um `skill_hash` (SHA-256), `model_id` und `data_classification`, jeweils mit CHECK-Constraints.
- Melden prüft das Modell gegen das Register für die angegebene Datenklasse. Nicht freigegebene Kombinationen werden abgelehnt (400).
- `GET /api/v1/analytics/laeufe` liefert einzelne Läufe (ADMIN, höchstens 500).

**Scheibe 2 (Modell-Register je Mandant), umgesetzt**

- V14 legt `tpr_model_approval` mit RLS an. Der Startbestand für `papplic` entspricht dem bisherigen Code-Stand.
- Alle Prüfungen (REST, `check_model_compliance`, Skill- und Prompt-Prüfung, Kostenmeldung, Vergleich) laufen gegen den Mandanten. Ein Modell ohne Eintrag ist nicht freigegeben (fail-closed).
- Pflege nur für ADMIN: `GET` und `PUT /api/v1/models/registry`. Sperren über `active=false`, ohne zu löschen.

**Scheibe 3 (Vergleichslog), umgesetzt**

- V15 legt `tpr_model_comparison` mit RLS an. Die Freigabe prüft den Mandanten. Gespeichert werden nur Kennzahlen.

**Offen**

- Frontend-Seite `/admin/governance` für Modell-Register und Lauf-Protokoll ist umgesetzt. Das Vergleichslog fehlt im Frontend bewusst, da sein Endpunkt das Dienst-Token braucht.
- Dienst-Token pro Mandant, siehe oben.
- Pro Mandant getrennte Dienst-Token. Heute gilt ein Token für alle Mandanten, und `tenantId` wird vom Aufrufer gesetzt. Das ist ein Restrisiko.
- Der Sync-Service ordnet Änderungen dem Systemkonto `SYSTEM_USER_ID` zu. Das ist eine Vereinfachung.
- Lauf-Protokoll ohne Paging (Obergrenze 500 Zeilen) und ohne Export.

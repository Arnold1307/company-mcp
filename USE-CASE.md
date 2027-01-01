# Anwendungsfälle – company-mcp (Konsolidierte TPR- & Skill-Governance-Plattform)

`company-mcp` vereint den Laufzeit-MCP-Server (`Tools`, `Prompts`, `Resources`), die Autoren- und Evaluationswerkstatt (ehemals `company-skill-path`) sowie den Governance- und Release-Hub (ehemals `KANON`) in einer mandantenfähigen Plattform mit PostgreSQL Row-Level Security (`USER > PROJECT > TENANT`).

## UC-1: Agent findet und lädt einen Skill über MCP

**Akteur:** KI-Agent (z. B. Claude Code, Cursor) über MCP (`/mcp/t/{tenantSlug}/p/{projectSlug}`).
**Ablauf:** `skill_search` liefert passende Einträge im wirksamen Satz (hybride Volltext- und `pgvector`-Suche) → `load_skill` lädt den freigegebenen Inhalt.
**Ergebnis:** Der Agent arbeitet ausschließlich mit den Tools, Prompts und Skills, die für seinen Mandanten, sein Projekt und den Nutzer freigegeben sind.

## UC-2: Persönlichen Skill entwerfen, per KI verbessern und evaluieren

**Akteur:** Entwickler (`/admin/my-skills`, `/admin/evals`).
**Ablauf:** Persönlichen Skill anlegen oder aus dem Katalog forken → mit dem KI-Draft-Assistenten (SSE) strukturieren → Live-Validierung und Security-Scan ausführen → im **Skill Eval Lab** (`/admin/evals`) mehrere Varianten mit `mustContain`- und `mustNotContain`-Assertions gegen zugelassene Modelle testen.
**Ergebnis:** Qualitativ geprüfter Skill-Entwurf mit nachvollziehbarer Versionshistorie und Benchmark-Ergebnis.

## UC-3: Skill einreichen, prüfen, im Vier-Augen-Prinzip freigeben und veröffentlichen

**Akteur:** Autor, Reviewer/Curator, Security Champion, Admin (`/admin/submissions`).
**Ablauf:** Autor reicht Skill ein (`POST /api/v1/submissions/{id}/submit`) → 6-stufige Qualitätskette inkl. Lizenzcheck läuft automatisch durch → ein zweiter Berechtigter prüft Diff und Findings und gibt frei (`APPROVE`, Vier-Augen-Prinzip) → Security/Admin hinterlegt die Eval-Attestierung → Curator/Admin veröffentlicht die Version (`PUBLISH`). Nach einer Änderung beginnt mit dem erneuten Einreichen eine neue Freigaberunde; frühere Freigaben zählen nicht mehr.
**Ergebnis:** Unveränderliches Tarball-Release, automatische Synchronisation in den `tpr_item`-Katalog (`PUBLISHED`) und Benachrichtigung der Abonnenten per SSE.

## UC-4: Skills im Projekt-Scope installieren und MCP-Konfiguration exportieren

**Akteur:** Projekt-Maintainer (`/admin/installations`, `/admin/projects`).
**Ablauf:** Freigegebene Skills mit SemVer-Range (`^1.0.0`) im Projekt-Scope installieren → Context-Budget (geschätzte Token-Auslastung) prüfen → `kanon.yaml` / `kanon.lock.yaml` oder das fertige `mcpServers`-JSON-Snippet kopieren.
**Ergebnis:** Reproduzierbare Version-Pins und sofort einsatzbereite MCP-Client-Konfiguration.

## UC-5: Notfall-Sperre (Kill-Switch) einer fehlerhaften oder kompromittierten Skill-Version

**Akteur:** Admin / Curator (`/admin/skills/:name`).
**Ablauf:** Wirkungsanalyse (`ImpactReport`) für die betroffene Version abrufen → Begründung eingeben und Widerruf zweistufig bestätigen (`REVOKE`).
**Ergebnis:** Version ist sofort als `REVOKED` markiert, betroffene Projekt-Installationen sehen den Warnhinweis samt Folgeversion, und ein manipulationssicherer Eintrag in der SHA-256-Audit-Hash-Kette wird geschrieben.

## UC-6: Community-Skills aus GitHub/GitLab entdecken und importieren

**Akteur:** Entwickler / Admin (`/admin/discover`).
**Ablauf:** Öffentliches oder internes Git-Repository registrieren (SSRF-geschützt) → gefundene `SKILL.md`-Dateien in der Vorschau prüfen → importieren. Für gemeinsame Bereiche entsteht dabei eine Einreichung wie in UC-3, nur im eigenen persönlichen Bereich erscheint der Skill sofort.
**Ergebnis:** Externe Skills gelangen erst nach Freigabe durch eine zweite Person in den gemeinsamen Katalog.

## UC-7: Regelvorschläge aus Befunden sichten (Triage)

**Akteur:** Prüfstand/Dienst (`POST /api/v1/rule-proposals`), Admin/Editor (`/admin/proposals`).
**Ablauf:** Externes System meldet wiederkehrenden Befund idempotent über `origin_system + external_source_id` → Reviewer sichtet den Markdown-Vorschlag in der Inbox und nimmt ihn an (`ACCEPT` → erzeugt eine Einreichung, die eine zweite Person freigibt) oder lehnt ihn mit Pflichtbegründung ab (`DISMISS`).
**Ergebnis:** Geschlossener Rückkanal von Produktions-/Review-Befunden in den Agenten-Wissensbestand.

## UC-8: Modell-Governance, KI-Routen und Ticketkosten steuern

**Akteur:** Admin (`/admin/governance`, `/admin/ai-governance`), Fachservice.
**Ablauf:** Modelle je Datenklasse (`PUBLIC` bis `RESTRICTED`) freigeben, KI-Routen je Zweck (`draft`, `review`, `semver`, `embedding`, `eval`, `chat`) und Tagesbudgets konfigurieren, Kosten je `laufRef` auswerten und die Integrität der Audit-Hash-Chain verifizieren.
**Ergebnis:** Volle Kosten- und Compliance-Kontrolle über alle KI-Aufrufe je Mandant.

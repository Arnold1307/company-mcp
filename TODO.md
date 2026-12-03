# TODO – TPR-Plattform (`company-mcp`)

Stand nach der Konsolidierung von `company-mcp`, `company-skill-path` und `KANON` am **16.11.2026**.
Die Vorgänger-Repositories `Arnold1307/company-skill-path` und `Arnold1307/KANON` sind vollständig in `company-mcp` überführt und auf GitHub als `ARCHIVED` markiert.

## Abgeschlossen (Konsolidierung & Härtung)

- [x] **Plattform-Konsolidierung in `company-mcp`:** Alle Module aus `company-skill-path` (`personalskill`, `skillcatalog`, `discover`, `eval`, `ruleproposal`, `ai`) und `KANON` (`org`, `governance`, Submissions, 6-Stufen-Qualitätskette, 4-Augen-Freigabe, Eval-Attestierung, Tarball-Releases, Scope-Installationen, SSE-Notifications, Audit-Hash-Chain) in das Spring-Boot-4.1.2-Backend und das Angular-22-Nx-Portal integriert.
- [x] **Mandantentrennung & RLS (`V24`–`V25`, `R__align_app_role_password.sql`):** Alle konsolidierten Tabellen unterliegen PostgreSQL `ENABLE + FORCE ROW LEVEL SECURITY` über die Rolle `tpr_app`.
- [x] **Interne Katalog-Synchronisation & Webhook-Kompatibilität:** Veröffentlichte Governance-Submissions synchronisieren ihren Skill-Inhalt direkt in `tpr_item` / `tpr_item_version` (`PUBLISHED`); die externen Sync-Endpunkte (`POST /api/v1/catalog/sync`, `POST /api/v1/items/sync-from-kanon` mit `X-Company-Mcp-Token`) bleiben für Drittsysteme kompatibel erhalten.
- [x] **Befund-Rückkanal & Triage (`/admin/proposals`):** Idempotente Annahme von Regelvorschlägen (`origin_system` + `external_source_id`, SHA-256-Hash) mit Annahme (`ACCEPT`) und begründungspflichtiger Ablehnung (`DISMISS`).
- [x] **Security- & Resilienz-Härtung:**
  - Session-basierter CSRF-Schutz (`XSRF-TOKEN` / `X-XSRF-TOKEN`) aktiv (`CsrfCookieFilter`, `SecurityConfig`), PAT- und Service-Token-Aufrufe ausgenommen.
  - Proxy-sicheres Rate-Limiting (`server.forward-headers-strategy: native`, keine ungeprüfte `X-Forwarded-For`-Auswertung).
  - Native `pgvector`-Cosine-Similarity-Suche (`<=>`) im `SemanticEmbeddingIndexer` mit automatischem JSONB-Fallback.
  - Automatischer SSE-Reconnect mit Exponential Backoff im Frontend (`sse-client.ts`).
  - Zweistufige Inline-Bestätigung vor destruktiven Aktionen (Versions-Widerruf, Submission zurückziehen, Skill-Installation entfernen).
- [x] **Durchgehende Testabdeckung:**
  - Backend: 509 Tests in 99 Testdateien, Stand 2026-12-02 (Unit- & Testcontainers-Integrationstests inkl. RLS, Governance-Lifecycle, CSRF, Default-Deny, Rate-Limiting).
  - Frontend: Alle 5 Nx-Projekte (`admin`, `shared-api`, `shared-auth`, `shared-types`, `shared-ui`) mit Jest-Tests und ESLint grün.
  - E2E: 6 Playwright-Tests (`frontend/e2e/skill-hub.spec.ts`) gegen den vollen Docker-Compose-Stack verifiziert.

## Stand 29.11.2026

- [x] **Gateway-Alias `test`:** Antworten liegen nur auf der Test-Classpath (`src/test/resources/gateway/fixed-replies/`). Das Spring-Profil `test` schaltet sie nicht ein. Aktiv nur mit `gateway.test-mode.enabled=true` und außerhalb von `prod`, `production`, `kubernetes` (`427e881`).

## Offene Ausbaupunkte (Roadmap)

- [ ] **Automatische Regressionsläufe bei Modellwechsel:** Bei Änderung einer Modellfreigabe im Modell-Register (`/admin/governance`) optional einen automatischen Hintergrund-Eval-Lauf für produktiv installierte Skills anstoßen.
- [x] **Mandantenspezifische Service-Tokens (umgesetzt):** `X-Company-Mcp-Token` kann pro Mandant in der Tabelle `tpr_service_token` (V27, nur Hash, RLS) verwaltet werden. Der globale `COMPANY_MCP_SERVICE_TOKEN` bleibt als Fallback. Offen: Oberfläche unter `/admin`.
- [ ] **Provenance-Signatur für externe Git-Importe:** Neben der bestehenden Lizenzprüfung (`LicenseCheck`) und dem SSRF-Schutz (`GitService`) optional Commit-Signaturen (GPG/SSH) beim Import über `/admin/discover` verifizieren.

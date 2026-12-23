---
name: rls-migration
description: "Neue Tabelle oder Schemaänderung in company-mcp – Flyway-Migration mit RLS-Policy, Rechten für tpr_app, Index und Isolationstest."
---

# Migration mit RLS

1. Nächste freie Nummer aus `backend/src/main/resources/db/migration/` ablesen; die Liste in `CLAUDE.md` kann hinterherhinken. Lücken (V22, V26) bleiben Lücken, bestehende Dateien bleiben unverändert.
2. Mandantentabelle vollständig in **einer** Datei: `tenant_id NOT NULL`, `ENABLE` und `FORCE ROW LEVEL SECURITY`, Policy `tenant_isolation` mit `USING` und `WITH CHECK` auf `NULLIF(current_setting('app.current_tenant_id', true), '')::uuid`, `GRANT` nur der nötigen Rechte an `tpr_app`. Vorlage: `V30__incident_closed.sql`.
3. Nachweise und Protokolle nur anfügen: kein UPDATE/DELETE-Recht plus Trigger, Vorlage `V31__governance_audit_log_append_only.sql`.
4. Eindeutigkeit und Indizes beginnen mit `tenant_id`.
5. Bestandsdaten und laufende alte Version bedenken: erst erweitern, später aufräumen.
6. Isolationstest nach dem Skill `audit-rls-enforcement`, Schritt 5.

Fertig, wenn `MigrationTest` und der Isolationstest grün sind und `CLAUDE.md` die Migration nennt.

---
name: profile-queries
description: "Langsame oder zu viele Datenbankabfragen in company-mcp finden – N+1, Resolver, Katalogsuche, Indizes, EXPLAIN unter RLS."
---

# Abfragen messen

1. Den Weg eingrenzen: ein Endpunkt oder MCP-Werkzeug, eine realistische Datenmenge.
2. Abfragen zählen mit eingeschaltetem SQL-Log in einem Integrationstest. Einmal mit 1 und einmal mit 20 Einträgen: Wächst die Anzahl mit, ist es N+1.
3. Langsame Abfrage mit `EXPLAIN (ANALYZE, BUFFERS)` als `tpr_app` und mit gesetztem Mandanten. Als Superuser fehlt die RLS-Bedingung, und der Plan ist ein anderer.
4. Abhilfe in dieser Reihenfolge: gebündelt laden (Vorbild: Versionen in `TprResolver`), in SQL filtern, Index mit `tenant_id` vorn, erst dann Cache.
5. Einen Test hinterlassen, der die Anzahl der Abfragen festhält.

Fertig, wenn Messwerte vor und nach der Änderung vorliegen.

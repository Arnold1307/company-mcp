---
name: audit-rls-enforcement
description: "Mandantentrennung (RLS) in company-mcp prüfen – Policy je Tabelle, TenantContext, Service-Token, tpr_app-Rechte, vor Release oder nach neuer Tabelle."
---

# RLS prüfen

1. Bestand aus den Migrationen erheben: jede Tabelle mit `tenant_id` und dazu `ENABLE`, `FORCE`, Policy mit `USING` und `WITH CHECK`, Rechte für `tpr_app`. Bewusste Ausnahmen (etwa `personal_access_token`) stehen in `CLAUDE.md`.
2. Jeden Datenzugriff rückwärts verfolgen: Vor der ersten Abfrage läuft `TenantContext.activate(...)` in derselben Transaktion. Asynchrones und Geplantes setzt den Mandanten selbst.
3. Woher kommt der Mandant? Aus dem angemeldeten Nutzer oder einem Token, das `ServiceTokenGuard.allowsTenant` geprüft hat. Ein Header allein genügt nicht.
4. Funktionen mit `SECURITY DEFINER`, Caches und SSE-Kanäle gesondert prüfen: Dort greift RLS nicht.
5. Nachweis als Test, der von `BaseIntegrationTest` erbt: Mandant B liest, ändert und zählt nichts von A; ohne Kontext kommen null Zeilen. Der Superuser des Containers umgeht RLS, `ownerConnection()` taugt daher nicht als Nachweis.

Fertig, wenn eine Tabelle mit allen Fundstellen vorliegt und jede Zeile geprüft oder begründet ausgenommen ist. Führe nur Ergebnisse auf, die du wirklich gemessen hast.

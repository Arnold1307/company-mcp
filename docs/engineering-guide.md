# company-mcp: Engineering- und Dokumentationsleitfaden

## Produkt und Architektur

company-mcp ist die TPR-Plattform mit Backend, Angular-Frontend und PostgreSQL/pgvector. Die öffentlich dokumentierten Funktionen, Sicherheits-Defaults und Start-/Testbefehle stehen in [README](../README.md) und [Introduction](../INTRODUCTION.md). [CLAUDE.md](../CLAUDE.md) beschreibt die Architektur und den Entwicklungsablauf im Detail.

## Dokumentationsquellen

- [README](../README.md) ist die erste Quelle für Schnellstart, Testprofile, Sicherheits-Defaults und Links zu weiterführender Doku.
- [Introduction](../INTRODUCTION.md) ist der Lesepfad für neue Mitwirkende.
- [CLAUDE.md](../CLAUDE.md) beschreibt Schichten, Datenfluss und Arbeitsablauf.
- [Lokale Demo](local-demo.md) dokumentiert die lokalen Demo-Identitäten und synthetischen Seed-Daten.
- Die bestehenden Prüf-Agents und Skills liegen unter [`.claude/agents/`](../.claude/agents/) und [`.claude/skills/`](../.claude/skills/); nutze diese statt neuer Duplikate für Build, Performance, Sicherheit und RLS.

## Entwicklungs- und Sicherheitsregeln

1. Vor Änderungen die betroffene Schicht und deren Verträge in CLAUDE.md identifizieren.
2. Datenbankänderungen, RLS-/Autorisierungsregeln, Backend-API, Frontend und E2E-Abdeckung gemeinsam betrachten.
3. Sicherheits-Defaults nicht lockern, um lokale Tests zu vereinfachen. Keine echten Nutzerinformationen, Tokens oder Daten in Demos/Evaluationsmaterial übernehmen.
4. README dokumentiert die gezielten Backend-, Frontend- und Playwright-Prüfungen; README/CLAUDE sind maßgeblich für die Befehle und Abhängigkeiten.
5. Aktualisiere lokalen Demo-Guide und Architekturdokumentation bei Änderungen an Setup, Seed-Daten, Rollen oder API-Verhalten.

## Qualität

Nutze vorhandene Agents `security-analyzer`, `performance-analyzer`, `test-optimizer` und `build-optimizer` bei passenden Aufgaben und die vorhandenen Skills zur RLS-, Test-, Query- oder Build-Prüfung. Links prüfen, `git diff --check` ausführen und Ergebnisse der Tests präzise berichten.

## Git-Historie und Pull Requests

Für freigegebene Historienbereinigungen gilt die lokale
[Checkliste](../.agents/skills/git-historienbereinigung/SKILL.md): Zugangsdaten zuerst
sperren oder rotieren, Referenzen und Sicherungen prüfen und GitHub-PR-Refs gesondert behandeln.

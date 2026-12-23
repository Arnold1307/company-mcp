---
name: analyze-test-coverage
description: "Testlücken in company-mcp finden – ungetestete Fehlerwege, Sicherheitsfälle, Nebenläufigkeit, welcher Test fehlt."
---

# Testlücken

Das Projekt hat kein Abdeckungswerkzeug im Build. Suche deshalb nach **Risiko**, nicht nach Prozent.

1. Zu jeder Klasse mit Entscheidungen in `governance`, `gateway`, `iam`, `mcp` und `evidence` den Test suchen, der sie nennt oder ihren Endpunkt aufruft.
2. Pro Klasse diese Fälle abhaken: fremder Mandant, fehlende Rolle, ungültige Eingabe, Wiederholung derselben Anfrage, gleichzeitige Änderung, Ausfall des Nachbardienstes.
3. Vor dem Umbau einer Klasse ohne Tests ihr heutiges Verhalten festhalten (Muster: `SkillSearchCharacterizationTest`).
4. Zahlen nur aus `backend/target/surefire-reports` eines eigenen Laufs nennen, mit übersprungenen Tests.

Fertig, wenn eine nach Risiko sortierte Liste mit Klasse, fehlendem Fall und vorgeschlagenem Testnamen vorliegt.

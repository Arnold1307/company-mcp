---
name: rest-endpunkt
description: "REST-Endpunkt in company-mcp anlegen oder ändern – Controller, SecurityConfig (default-deny), Rolle, Service-Token, CSRF, Fehlerantwort, Angular-Client."
---

# REST-Endpunkt

1. Wer ruft auf? Nutzer (PAT oder Sitzung) oder Dienst (`X-Company-Mcp-Token`). Danach richten sich Pfad, `SecurityConfig` und Prüfung.
2. `SecurityConfig` verweigert alles nicht Genannte. Ein `permitAll` für Dienst-Aufrufe steht mit Begründung daneben, und der Controller prüft `ServiceTokenGuard`: mit Mandant `allowsTenant`, ohne `matches`.
3. Test zuerst: Erfolg, 401, 403, ungültige Eingabe, fremder Mandant. Fremd und unbekannt antworten beide mit 404.
4. Mandant und Person aus dem angemeldeten Nutzer. Eine verschachtelte ID muss zum Elternobjekt im Pfad gehören.
5. Typisierter Request mit Längen- und Wertprüfung; Fehler über `GlobalExceptionHandler`.
6. Listen begrenzen. Öffentliche und Token-Endpunkte in die Ratenbegrenzung aufnehmen.
7. Frontend: Typen und Aufruf in `frontend/libs/shared`.

Fertig, wenn alle Fälle aus Schritt 3 grün sind und der Endpunkt in `CLAUDE.md` steht.

# company-mcp: lokale Demo

Architektur, Sicherheitsgrenzen und Änderungsregeln: [Engineering-Leitfaden](engineering-guide.md).

Den Stack im Repository-Root mit `docker compose up -d --build` starten und
das Portal unter `http://localhost:4200` oeffnen. Im Docker-Demo-Build stehen
Ein-Klick-Logins bereit:

| Konto | Rolle | Zugriff |
|---|---|---|
| Alice (Admin) | ADMIN | Tenant-Administration |
| Bob (Editor) | EDITOR | Demo-Projekt `demo-shop` |
| Carol (Viewer) | VIEWER | Lesender Portalzugriff |

Die Datenbankmigrationen legen synthetische Benutzer, Tokens, Projekte und
Kataloginhalte an. Die Bildschirmaufnahme zeigt Alice im angemeldeten Portal;
es werden keine Login-Seiten oder echten Zugangsdaten abgebildet.

![Angemeldetes company-mcp-Portal als Alice Admin mit lokalen Demo-Daten](screenshots/ui.png)

Nur fuer lokale Tests verwenden. Die Seed-Tokens sind keine Produktionszugriffe;
Compose-Ports bleiben an Loopback gebunden und duerfen nicht nach aussen
exponiert werden.

Der isolierte Screenshot-Stack ist inzwischen gestoppt; sein PostgreSQL-Volume
mit Demo-Konten und Seed-Daten bleibt erhalten. `docker compose down -v` wuerde
es loeschen.

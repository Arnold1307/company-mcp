---
name: optimize-build-time
description: "Langsamen Build oder langsame CI in company-mcp untersuchen – Maven, Testcontainers, Nx, Docker-Image, GitHub Actions."
---

# Bauzeit

1. Messen: Zeiten je Schritt aus dem letzten CI-Lauf, lokal die Testzeiten aus `backend/target/surefire-reports`. Zwei Läufe, denn der erste füllt Caches.
2. Den größten Block zuerst. Häufige Ursachen: viele verschiedene Spring-Kontexte (abweichende Properties oder Mock-Beans je Testklasse), mehrere Datenbank-Container, unnötig neu gebaute Docker-Schichten.
3. Frontend: `npx nx affected` für Zwischenläufe; vor dem Merge läuft alles.
4. Prüfungen bleiben erhalten. Ein schnellerer Build durch weniger Tests, Checkstyle oder Trivy ist kein Gewinn.

Fertig, wenn gemessene Zeiten vor und nach der Änderung sowie die gleiche Testanzahl belegt sind.

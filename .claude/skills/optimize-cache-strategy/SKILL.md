---
name: optimize-cache-strategy
description: "Zwischenspeicher in company-mcp prüfen oder ändern – ResolutionCache, TTL, Invalidierung, veraltete Skills nach Veröffentlichung oder Widerruf."
---

# Cache prüfen

1. Belege zuerst, dass der Zugriff ohne Cache zu langsam ist (Skill `profile-queries`).
2. Der Schlüssel enthält den Mandanten und alles, wovon das Ergebnis abhängt. Vorbild und Ort: `ResolutionCache` im Paket `resolution`.
3. Alle schreibenden Wege auflisten, die das Ergebnis ändern: Veröffentlichen, Widerruf, Abo, Rolle, Installation. Für jeden festlegen: sofort leeren oder begründet bis zur TTL warten.
4. **Widerruf und Rechteentzug wirken sofort.** Dafür ist TTL keine Antwort.
5. Größe begrenzen. Tokens und Rechte nur mit sofortiger Invalidierung zwischenspeichern.

Fertig, wenn zu jedem schreibenden Weg ein Test zeigt, was danach gelesen wird.

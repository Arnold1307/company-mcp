# Workflow – company-mcp (TPR-Plattform)

Drei Abläufe bestimmen das Verhalten: der Lebenszyklus eines Katalogeintrags, der Sync aus KANON und die Freigabe eines Modells. Alle Schreibzugriffe von Diensten verlangen das Dienst-Token.

## 1. Lebenszyklus eines Katalogeintrags

```
DRAFT ──► PUBLISHED ──► DEPRECATED ──► ARCHIVED
  │           │
  │           └─ Diff und Vorschau im Portal; Abos bestimmen die Auslieferung
  └─ Bearbeitung mit Optimistic Locking
```

| Übergang | Wer | Hinweis |
|---|---|---|
| DRAFT → PUBLISHED | Editor, Admin | Version wird für Agenten sichtbar |
| PUBLISHED → DEPRECATED | Editor, Admin | Bleibt auffindbar, wird nicht mehr empfohlen |
| → ARCHIVED | Admin | Nicht mehr im wirksamen Satz |

## 2. Sync aus KANON

1. KANON veröffentlicht eine Skill-Version (nur `CURATOR` oder `PLATFORM_ADMIN`).
2. KANON sendet sie an `POST /api/v1/catalog/sync` oder `POST /api/v1/items/sync-from-kanon` mit Header `X-Company-Mcp-Token`.
3. company-mcp prüft das Token. Fehlt es oder passt es nicht, antwortet der Dienst mit 401.
4. Das Item wird mit `sha256` angelegt. Eine veröffentlichte Version mit anderem Inhalt gibt 409.
5. Der Eintrag erscheint im wirksamen Satz der Projekte, die ihn abonniert haben.

Ohne Token sendet KANON keine Veröffentlichung.

## 3. Modellfreigabe und Kostenmeldung

```
Admin pflegt Register je Datenklasse ──► Fachservice meldet Lauf mit modelId + dataClassification
        │                                              │
        ▼                                              ▼
  Fehlt Eintrag → nicht freigegeben           Speicherung nur bei Freigabe
                                                       │
                                                       ▼
                                  Admin wertet Kosten je laufRef aus
```

- Vergleichslog: nur Kennzahlen, je Mandant (RLS). Kein Modellaufruf durch company-mcp.
- Kostenmeldung: Dienst-Token erforderlich; Auswertung nur für ADMIN.

## Offen

- Regressionsläufe bei Modell- und Skill-Wechsel (vor Schritt 2 einzuordnen).
- Klärung, ob Team-Regeln an den Prüfstand ausgeliefert werden.

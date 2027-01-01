# Workflow – company-mcp (Konsolidierte TPR- & Skill-Governance-Plattform)

Vier Kernabläufe bestimmen das Verhalten der konsolidierten Plattform:
1. **Skill-Autoren- & Governance-Workflow** (von der persönlichen Entwurfswerkstatt über die 6-stufige Qualitätsprüfung und Vier-Augen-Freigabe bis zur Veröffentlichung & MCP-Auslieferung)
2. **Regelvorschlag-Triage** (Befund-Rückkanal aus externen Prüfsystemen)
3. **Lebenszyklus klassischer TPR-Katalogeinträge** (Tools, Prompts, Resources)
4. **KI-Modellfreigabe, Gateway-Budgetierung & Lauf-Kostenmeldung**

---

## 1. Konsolidierter Skill-Lebenszyklus (Authoring → Governance → Release → MCP)

```
Persönlicher Entwurf (/admin/my-skills, KI-Draft / Live-Lint / Eval Lab)
   │
   ▼
Einreichung (Submission DRAFT ──► CHECKING ──► 6-stufige Qualitätsprüfung + Lizenzcheck per SSE)
   │                                                    │
   │                                                    ▼
   │                                                IN_REVIEW
   │                                                    │
   │                             Vier-Augen-Freigabe (Autor ≠ Reviewer, evtl. Security Champion)
   │                                                    ▼
   │                                                 APPROVED
   │                                                    │
   │                             Eval-Attestierung + Veröffentlichung (CURATOR / ADMIN)
   ▼                                                    ▼
PUBLISHED ──► Tarball-Bundle + interner Sync in tpr_item (PUBLISHED) ──► Scope-Installation & MCP-Auslieferung
   │
   └────────► Notfall-Sperre (Kill-Switch / REVOKE mit Wirkungsanalyse & Benachrichtigung)
```

| Schritt | Wer | Gate / Prüfung | Ergebnis |
|---|---|---|---|
| **1. Entwurf & Test** | Entwickler / Autor | Live-Validierung, KI-Security-Scan, Multi-Modell-Eval (`/admin/evals`) | Persönlicher Skill oder Einreichungs-Entwurf |
| **2. Einreichung** | Autor; automatisch bei Anlegen, Import, Regelvorschlag und Team-Veröffentlichung in gemeinsame Bereiche | Pflichtfelder, Scope/Kategorie, optionaler GitLab-MR (`kanon.gitlab.enabled`) | 6-stufige Qualitätskette startet |
| **3. Qualitätskette** | Automatisch | Struktur, Frontmatter, Prompt-Sicherheit, Secrets, Lizenz, KI-Review | Score (0–100), Ampel (`GREEN`/`YELLOW`/`RED`), Findings |
| **4. Review & Freigabe** | Reviewer / Curator | Vier-Augen-Prinzip (`authorId != reviewerId`, keine Freigabe selbst geschriebener Dateien), Freigaben gelten nur bis zum nächsten Einreichen, keine blockierenden Findings | Status `APPROVED` oder `CHANGES_REQUESTED` / `REJECTED` |
| **5. Eval-Attestierung** | Security / Admin | Nachweis eines bestandenen Regressions-/Eval-Laufs | `skill_eval_attestation` gespeichert |
| **6. Veröffentlichung** | Curator / Admin | Eval-Attestierung liegt vor | Unveränderliche `skill_version` (`PUBLISHED`) + Tarball + automatischer Sync als `tpr_item` |
| **7. Installation & MCP** | Projektteam / Agent | SemVer-Range-Auflösung (`^1.0.0`), Context-Budget-Prüfung | `kanon.yaml`, `kanon.lock.yaml`, Auslieferung über `/mcp/t/{tenant}/p/{project}` |
| **8. Notfall-Sperre** | Admin / Curator | Wirkungsanalyse (`ImpactReport`) + zweistufige Bestätigung | Status `REVOKED`, Benachrichtigung betroffener Scopes, Audit-Hash-Chain-Eintrag |

---

## 2. Regelvorschlag-Weg (Befund-Rückkanal)

```
Prüfstand / CI-Befund ──► POST /api/v1/rule-proposals (X-Skill-Path-Token / X-Company-Mcp-Token oder Auth)
                                 │
                                 ▼
                    Eingang (OPEN, idempotent über origin_system + external_source_id)
                                 │
                                 ▼
                    Triage in /admin/proposals (ADMIN / EDITOR)
                      ├── ACCEPT  ──► Erzeugt eine Einreichung, Veröffentlichung nach Freigabe durch eine zweite Person
                      └── DISMISS ──► Ablehnung mit Pflichtbegründung
```

---

## 3. Lebenszyklus eines TPR-Katalogeintrags (`/admin/items`)

```
DRAFT ──► PUBLISHED ──► DEPRECATED ──► ARCHIVED
  │           │
  │           └─ Diff und Vorschau im Portal; Scope-Auflösung (USER > PROJECT > TENANT)
  └─ Bearbeitung mit Optimistic Locking (@Version, HTTP 409 bei Konflikt)
```

---

## 4. Modellfreigabe, KI-Gateway und Kostenmeldung

```
Admin pflegt Modell-Register (/admin/governance) & KI-Routen (/admin/ai-governance)
        │
        ├──► KI-Gateway (/llm/v1/chat/completions, /messages, /embeddings) prüft Alias, Datenklasse & Euro-Budget
        │
        └──► Fachservice meldet Laufkosten (POST /api/v1/analytics/kosten mit X-Company-Mcp-Token)
                                                       │
                                                       ▼
                                  Admin wertet Kosten je laufRef & Einzel-Läufe aus
```

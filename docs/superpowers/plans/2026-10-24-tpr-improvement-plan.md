# TPR-Plattform — Verbesserungsplan (Ist-Analyse, Maßnahmen, Features)

**Datum:** 2026-10-24
**Status:** Runde 1 umgesetzt, offene Punkte in Abschnitt 6.2 (Stand 2026-10-24). Nicht committet.
**Geltungsbereich:** Backend (Spring Boot / MCP), Frontend (Angular / Nx), Dokumentation, Tests

---

## 1. Ausgangslage (Baseline)

| Bereich | Stand vor dieser Runde |
|---|---|
| Backend-Tests | 144 Tests, alle grün — **nur mit laufendem Docker** (Testcontainers). Ohne Docker-Daemon fallen 124 Tests mit `NoClassDefFoundError` aus; das ist kein Code-Fehler. |
| Frontend-Tests | 177 Tests in 5 Nx-Projekten, alle grün |
| Spring Boot | 3.4.1 — **Spring AI 2.0.2 ist gegen Spring Boot 4.1.2 gebaut**. Die Jackson-Pins in `pom.xml` sind Workarounds für genau diesen Versionsmismatch. |
| Testcontainers | 1.21.4 — inkompatibel mit Docker 29 (Docker-API ≥ 1.44 wird nicht ausgehandelt) |
| Angular / Nx | 18.2 / 19.8 — Angular aktuell 22.x, Nx 24.x |
| Dokumentation | `CLAUDE.md` veraltet (Stage-1-Status, V1–V8, Enforcement-Konzept), `project.md` nennt Enforcement nicht korrekt als entfernt |

---

## 2. Befunde

### 2.1 Sicherheit (Priorität P0/P1)

| ID | Schwere | Befund | Ort |
|---|---|---|---|
| S-1 | **P0 kritisch** | **IDOR beim Token-Widerruf.** `DELETE /api/v1/tokens/{id}` ruft `deleteById` ohne Prüfung auf, ob das Token dem Aufrufer gehört. Da `tpr_app` Owner von `personal_access_token` ist (V4), greift RLS dort nicht — jeder authentifizierte Nutzer kann **Tokens beliebiger Nutzer und Tenants** löschen. | `portal/TokenController.java` (revoke), `V4__…sql` |
| S-2 | P1 | **Embedding-Key-Leak an falschen Endpunkt.** `anthropic.api-key` wird als `x-api-key` an `https://api.anthropic.com/v1/embeddings` gesendet. Dieser Endpunkt existiert laut eigener Doku nicht. Der produktive Key geht also an einen fremden/falschen Dienst bzw. verursacht stündlich fehlschlagende Requests. | `search/EmbeddingService.java`, `application.yml` |
| S-3 | P2 | Default-Secrets in `application.yml` (`ENTRA_CLIENT_SECRET:change-me`, DB `tpr_app/tpr_app`). Für Produktion gefährlich, weil sie still greifen. | `application.yml` |
| S-4 | P2 | Fehlertexte aus Exceptions (`e.getMessage()`) gehen in MCP-Antworten (`RuntimeException("Error in … : " + e.getMessage())`). Interne Details können leaken. | `mcp/*Adapter.java`, `McpToolProvider.java` |
| S-5 | P2 | `/mcp/**` ist in `SecurityConfig` mit `permitAll()` freigegeben. Auth erfolgt erst im Transport-Kontext (`McpAuthService`). Das funktioniert, ist aber eine fragile Doppelung. | `config/SecurityConfig.java` |
| S-6 | P3 | Frontend speichert PAT in `localStorage` (XSS-lesbar). Im Login-UI wird gewarnt; bessere Lösung: nur Cookie-Session. | `libs/shared/auth/.../auth.service.ts` |

### 2.2 Korrektheit / Bugs

| ID | Schwere | Befund | Ort |
|---|---|---|---|
| B-1 | P1 | `POST /api/v1/tokens` ohne `name` wirft `NullPointerException` (`Map.of` akzeptiert keine `null`-Werte) → 500 statt 400. | `TokenController.create` |
| B-2 | P1 | Ungültiges `expiresAt` (kein ISO-8601) → `DateTimeParseException` → 500 statt 400. | `TokenController.create` |
| B-3 | P2 | Telemetrie läuft fire-and-forget auf eigenem Thread. Fehler werden **still verschluckt** (kein Log), Threads sind unbegrenzt. | `telemetry/TelemetryService.java` |
| B-4 | P2 | `PatAuthenticationManager` baut die Projekt-Rollen-Map mit `Collectors.toMap` ohne Merge-Funktion. Bei doppelten Bindings wäre das ein `IllegalStateException` → Login-500. Das Schema (`UNIQUE (user_id, scope_type, scope_id)`) verhindert es heute, die Stelle ist aber fragil. | `iam/PatAuthenticationManager.java` |
| B-5 | P2 | Lebenszyklusregel „genau eine PUBLISHED-Version je Item/Channel“ wird **nur in der Anwendung** geprüft. Zwei parallele `publish`-Aufrufe können beide durchgehen. | `catalog/VersionService.java`, Schema |
| B-6 | P2 | `PatAuthenticationManager` schreibt bei **jedem** Request `last_used_at` → unnötige Schreiblast. | `iam/PatAuthenticationManager.java` |
| B-7 | P2 | Embedding-Defaults inkonsistent: `voyage-3-lite` ist 512-dimensional, Default-Dimension ist 1536, Spalte `vector(1536)`. Mit Voyage-Endpunkt wäre jeder Insert ein Dimensionsfehler. | `application.yml`, `V7` |
| B-8 | P3 | `ItemService.update` übernimmt `displayName` unbedingt; bei fehlendem Feld würde er mit `null` überschrieben (Validierung prüfen). | `catalog/ItemService.java` |
| B-9 | P3 | Doppelter Alias im Frontend: `ItemService.get` und `getById` tun dasselbe. | `libs/shared/api/.../item.service.ts` |
| B-10 | P3 | `isAuthFlowEndpoint` nutzt `url.includes(prefix)` — zu grob (matcht auch Pfade, die `/oauth2/` nur enthalten). | `libs/shared/auth/.../auth.interceptor.ts` |

### 2.3 Technische Schuld / Performance

| ID | Befund |
|---|---|
| T-1 | Veraltete Stacks: Spring Boot 3.4.1 (Mismatch zu Spring AI 2.0.2), Testcontainers 1.x, springdoc 2.7, Flyway 10.x, Angular 18, Nx 19, TypeScript 5.5. |
| T-2 | Workarounds im `pom.xml` (Jackson-BOM-Pin, jackson-core-Pin) entfallen mit Boot 4. |
| T-3 | `ItemController.list` lädt **alle Items des Tenants** und filtert in Java (Typ, Scope, Projekt). Skaliert schlecht; Filter gehören in die SQL-Abfrage. |
| T-4 | `TprResolver` lädt pro Name die Version separat (N+1 auf `tpr_item_version`). |
| T-5 | `ResolutionCache` ist prozesslokal und wird bei **jedem** Schreibzugriff komplett geleert (`invalidateAll`). Bei mehreren Instanzen inkonsistent. |
| T-6 | `ItemService`/`VersionService` verwenden keine optimistische Sperre (`@Version`). Parallele Edits überschreiben sich still. |
| T-7 | Keine Paginierung bei Listen-Endpunkten. |
| T-8 | Keine Rate-Limits auf `/mcp/**` und `/api/v1/tokens`. |
| T-9 | Die Tests verwenden `Thread.sleep`/Polling-Muster teilweise, Telemetrie-Assertions sind zeitabhängig. |
| T-10 | Frontend-Testlauf: „worker process has failed to exit gracefully“ — offene Timer/Handles in Tests. |

### 2.4 Dokumentation

| ID | Befund |
|---|---|
| D-1 | `CLAUDE.md` beschreibt Stage 1 als offen, nennt nur V1–V8 und listet Enforcement (PFLICHT/STANDARD/OPTIONAL), das in V9 entfernt wurde. |
| D-2 | `project.md` spricht von „Stage 2 active“; Stage-2-Tasks sind im Ledger größtenteils abgeschlossen. |
| D-3 | Keine Dokumentation der Token-Endpunkte (Fehlercodes, Ownership-Regeln) und der Embedding-Konfiguration im Betrieb. |

---

## 3. Maßnahmen (nach Priorität)

### P0 — Sofort (Sicherheit)
1. **S-1 beheben:** `revoke` nur für eigene Tokens (`userId` + `tenantId` prüfen), sonst 404 (kein Existenz-Orakel). Test: Bob kann Alices Token nicht widerrufen.
2. **S-2 beheben:** Embedding-Key getrennt konfigurierbar (`search.embedding.api-key`), kein stiller Fallback auf den Anthropic-Key. Standard-URL bleibt konfigurierbar; ohne eigenen Key ist Embedding aus.

### P1 — Korrektheit
3. **B-1, B-2:** Validierung der Token-Anfrage (`name` Pflicht, `expiresAt` ISO-8601) → 400 mit klarer Meldung.
4. **B-3:** Telemetrie-Fehler loggen (WARN mit Kontext), nicht verschlucken.
5. **B-4:** `toMap` mit Merge-Funktion (defensiv).
6. **B-5:** Partieller Unique-Index `WHERE lifecycle = 'PUBLISHED'` auf `(item_id, channel)` — Migration **V10**. Verhindert Doppel-Publish auch bei Nebenläufigkeit.
7. **B-6:** `last_used_at` nur schreiben, wenn älter als 60 s.
8. **B-7:** Embedding-Konfiguration konsistent dokumentieren; Dimension muss zur Spalte passen (Validierung beim Start, wenn Embedding aktiv ist).

### P2 — Technische Modernisierung
9. **T-1/T-2 Backend:** Spring Boot **4.1.2** (passend zu Spring AI 2.0.2), springdoc 3.x, Testcontainers 2.x, Flyway 12.x, Jackson-Pins entfernen. Testmodule auf Boot-4-Namen umstellen (`spring-boot-starter-security-oauth2-client`, `spring-boot-webtestclient`, `testcontainers-postgresql`).
10. **Testcontainers 2.x:** behebt die Docker-29-Inkompatibilität.
11. **T-3:** Filter (Typ, Scope, Projekt) in die Repository-Abfrage verschieben.
12. **T-4:** Versionen per Join/Batch laden.
13. **T-6:** `@Version` auf `tpr_item` und `tpr_item_version` (Lost-Update verhindern) — Antwort mit 409 bei Konflikt.
14. **T-7/T-8:** Paginierung (`page`, `size`) und Rate-Limit für `/mcp/**` und Token-Endpunkte.

### P3 — Frontend
15. **Angular 18 → 22 und Nx 19 → 24** schrittweise (`ng update` je Major). Jede Stufe mit grünem Testlauf.
16. **B-9, B-10:** Doppelten Alias entfernen, Interceptor-Prefix-Match präzisieren.
17. **S-6:** Mittelfristig Cookie-Session als Standard, PAT nur als Opt-in für Skripte.
18. **Testhygiene:** Offene Handles im Jest-Lauf finden (`--detectOpenHandles`) und beheben.

### P4 — Dokumentation
19. `CLAUDE.md` und `project.md` auf den Ist-Stand bringen (V1–V10, Enforcement entfernt, Stage-Status, Versionen).
20. Token-API und Embedding-Betrieb dokumentieren.

---

## 4. Feature-Vorschläge

Priorisiert nach Nutzen für Admins und Entwickler. Nicht Teil dieser Runde, aber als Backlog vorbereitet.

| Feature | Nutzen | Aufwand |
|---|---|---|
| **Audit-Log** (wer hat wann welches Item/Version geändert/publiziert) | Compliance, Nachvollziehbarkeit | M |
| **Versions-Diff** im Portal (zwei Versionen vergleichen) | Reviews, sichere Publishes | M |
| **Token-Scopes** (read-only Tokens, Ablauf-Erinnerung) | Least privilege für CI/Skripte | M |
| **Import/Export** von Items als YAML/JSON-Bundle | Migration, Backups, Git-Workflows | M |
| **Webhooks / Events** bei Publish/Deprecate | Integration in Chat-Clients/CI | M |
| **Tags & Kategorien** für Items, Filter im Portal | Auffindbarkeit bei vielen Items | S |
| **Hybrid-Suche im Portal** (Endpunkt `/search` existiert bereits) | Schnelles Finden | S |
| **Dark-Mode & Tastatur-Navigation** (ThemeService existiert) | UX, Barrierefreiheit | S |
| **Bulk-Aktionen** (mehrere Items publishen/archivieren) | Pflegeaufwand | S |
| **Rate-Limit-Anzeige & Metriken** (Micrometer/Prometheus) | Betrieb | S |

---

## 5. Test- und Qualitätsstrategie

- **TDD für jeden Bugfix:** erst fehlschlagender Test, dann Fix.
- **Backend:** Integrationstests mit Testcontainers (Docker muss laufen). Neue Tests: `TokenControllerSecurityTest` (IDOR), `TokenControllerValidationTest` (400-Fälle), `EmbeddingConfigTest` (Key-Trennung), `MigrationTest` für V10 (Partial-Unique-Index).
- **Frontend:** Jest-Tests für Interceptor-Pfadlogik, Alias-Entfernung, Auth-Service.
- **Regression:** Vor und nach jeder Phase vollständiger Lauf beider Suiten.

---

## 6. Umsetzungsstand

### 6.1 Erledigt

| Nr. | Maßnahme | Ergebnis |
|---|---|---|
| 1 | Baseline Backend (mit laufendem Docker) | 144/144 grün (vorher Docker-Fehler, kein Code-Fehler) |
| 2 | Baseline Frontend | 177/177 grün |
| 3 | **S-1** Token-IDOR behoben | `DELETE /tokens/{id}` nur für eigene Tokens, fremde → 404. Test: `TokenControllerTest` |
| 4 | **S-2** Embedding-Key getrennt | Eigener Key `search.embedding.api-key`; Anthropic-Key wird nicht mehr genutzt; URL ohne Default, Embeddings nur bei Key **und** URL aktiv. Test: `EmbeddingConfigTest` |
| 5 | **B-1 / B-2** Token-Validierung | `CreateTokenRequest` mit `@NotBlank`/`@Size`; ungültiges `expiresAt` → 400. Tests: `TokenControllerTest` |
| 6 | **B-3** Telemetrie-Fehler loggen | Fehler werden als WARN mit Kontext geloggt, nicht mehr verschluckt |
| 7 | **B-4** `toMap` mit Merge-Funktion | Bei Duplikaten gewinnt die stärkere Rolle (`ADMIN` > `EDITOR` > `VIEWER`) |
| 8 | **B-5** V10 Partial-Unique-Index | `uq_tpr_item_version_one_published`. Test: `MigrationTest.v10RejectsSecondPublishedVersionInSameChannel` |
| 9 | **Bug im Zuge von B-5 gefunden** | `VersionService.publish` flusht die Deprecation jetzt vor dem Publish (`saveAndFlush`), sonst kann der Index beim UPDATE-Reihenfolge-Zufall greifen. Test: `VersionPublishIntegrationTest` |
| 10 | **B-6** `last_used_at` gedrosselt | Schreibt höchstens einmal pro Minute |
| 11 | **Bug gefunden** MCP-Transport NPE | `McpConfig` setzte `authorization=null` in den Transport-Kontext. Die aktuelle MCP-SDK verwirft `null`-Werte (NPE). Der Schlüssel wird jetzt weggelassen. |
| 12 | **Boot 3.4.1 → Boot 4.1.2** | Passend zu Spring AI 2.0.2. Die Jackson-Pins sind entfernt. Siehe 6.3 Upgrade-Notizen |
| 13 | Testcontainers 1.21 → 2.0.5 | Behebt die Docker-29-Inkompatibilität. Module umbenannt, siehe 6.3 |
| 14 | springdoc 2.7 → 3.1.1, Flyway → 12.4 (über BOM) | — |
| 15 | Backend-Tests | **153/153 grün** auf Boot 4 (Docker läuft) |
| 16 | Angular 18 → 22.2.3, Nx 19.8 → 24.0.1, TypeScript 5.5 → 6.0.3, Node 20 → 24 (Dockerfile) | Über `nx migrate` (98 Migrationen) und manuelle Nacharbeit, siehe 6.3 |
| 17 | **B-9** doppelter Alias `ItemService.getById` entfernt | Callers nutzen `get` |
| 18 | **B-10** Interceptor-Pfadprüfung | Prüft jetzt den URL-Pfad. `/api/v1/items/oauth2/…` bekommt den Bearer-Header. Test: `auth.interceptor.spec.ts` |
| 19 | **Frontend-Templates** auf Built-in-Control-Flow | 59 `*ngIf`/`*ngFor` → `@if`/`@for` (8 Templates) |
| 20 | **OnPush** | Explizites `Eager` entfernt (Default ist jetzt OnPush). Navbar und Login auf Signals umgestellt, damit OnPush korrekt rendert |
| 21 | Output-Name | `NavbarComponent.search` → `searchChange` (kollidierte mit dem DOM-Event `search`) |
| 22 | Jest 30, jest-preset-angular 17 | Test-Setup auf neue API umgestellt; `window.location` durch Naht in `AuthService.redirectTo` ersetzt |
| 23 | Lint | **0 Fehler** (vorher 73 Probleme durch angular-eslint 22) |
| 24 | Frontend-Tests | **179/179 grün** (vorher 177; +2 Interceptor-Tests) |
| 25 | Dokumentation | `CLAUDE.md`, `project.md` auf Ist-Stand gebracht (V1–V10, Enforcement entfernt, Stacks) |
| 26 | **S-4** Fehlertexte in MCP-Antworten | Unerwartete Fehler liefern „Internal error in <op> (ref <uuid>)“; Details stehen nur im Server-Log unter derselben ref (`McpErrors`). IllegalArgument-Meldungen bleiben, sie sind beabsichtigt. Tests: `McpErrorsTest` |
| 27 | Backend-Tests nach S-4 | **155/155 grün** |

### 6.2 Offen (bewusst nicht in dieser Runde)

| ID | Thema | Begründung für die Zurückstellung |
|---|---|---|
| S-3 | Default-Secrets (`ENTRA_CLIENT_SECRET:change-me`, DB-Passwort `tpr_app`) | Brauchen eine Entscheidung zur Deployment-Konfiguration (Secret-Store). Vorschlag: Start verweigern, wenn Default im Profil `prod` aktiv ist |
| S-5 | `/mcp/**` ist `permitAll()` | Auth passiert im Transport-Kontext. Umbau auf Security-Filter ist eigenes Thema |
| S-6 | PAT im `localStorage` | Architekturentscheidung (Cookie-Session als Standard) |
| B-7 | Embedding-Dimension (`vector(1536)`) vs. Voyage `voyage-3-lite` (512) | Erfordert Migration für die Spalte; nur relevant, sobald ein Embedding-Provider eingerichtet wird |
| B-8 | `ItemService.update` übernimmt `displayName` ohne Null-Prüfung | Durch `@NotBlank` in `UpdateItemRequest` faktisch abgedeckt; nicht separat getestet |
| T-3 | Listenfilter in Java statt SQL | Skaliert mit Itemanzahl; eigenes Refactoring des Repository |
| T-4 | N+1 bei Version-Lookup im Resolver | Messung nötig |
| T-5 | Prozesslokaler Cache | Bei mehreren Instanzen inkonsistent; Lösung (z. B. Redis oder kurze TTL) ist eine Architekturentscheidung |
| T-6 | Optimistische Sperre (`@Version`) | Schema-Änderung und 409-Handling; eigene Aufgabe |
| T-7 / T-8 | Paginierung, Rate-Limits | Feature-Entscheidung |
| — | Nx-Migrationen mit KI-Prompts | 3 Prompts blieben offen (flat config, ts-jest `isolatedModules`, `ban-types`). Lint und Tests sind grün, daher nicht nötig. Die Dateien `tools/ai-migrations` wurden nicht übernommen. |
| — | TypeScript 7 | Angular 22 erlaubt bisher nur TypeScript `>=6.0 <6.1`. Migration folgt, sobald Angular es unterstützt. |
| — | `paths` ohne `baseUrl` | TypeScript 6 deprecatet `baseUrl`. Die Pfade sind jetzt relativ (`./libs/...`). Die Angular-Auflösung funktioniert damit. |

### 6.3 Upgrade-Notizen (Breaking Changes, die wir gesehen haben)

**Backend (Spring Boot 4.1.2)**

- Flyway-Autokonfiguration liegt in `spring-boot-starter-flyway`. Ohne diesen Starter läuft **keine Migration** beim Start, die Tests scheitern dann mit `missing table`.
- `spring-boot-starter-oauth2-client` heißt jetzt `spring-boot-starter-security-oauth2-client`.
- `WebTestClient` wird nicht mehr automatisch erzeugt. `@AutoConfigureWebTestClient` aus `org.springframework.boot.webtestclient.autoconfigure` in `BaseIntegrationTest` setzen. Dazu die Testabhängigkeit `spring-boot-webtestclient`.
- Testcontainers 2: Artefakte `testcontainers-postgresql` und `testcontainers-junit-jupiter`. `PostgreSQLContainer` ist nicht mehr generisch, Paket `org.testcontainers.postgresql`.
- MCP-SDK: `McpTransportContext` lehnt `null`-Werte ab (NPE auf dem Request-Pfad).
- springdoc 3.x für Boot 4. Die Jackson-BOM- und jackson-core-Pins sind entfallen, weil Boot 4 Jackson 3 selbst verwaltet.

**Frontend (Angular 22.2.3, Nx 24)**

- `ng update` funktioniert in Nx-Workspaces ohne `angular.json` nicht. Der Weg ist `nx migrate latest` und dann `nx migrate --run-migrations`.
- Alle `@angular/*`-Pakete müssen auf **dieselbe** Version. Sonst ERESOLVE an exakten Peer-Pins. Lockfile vorher löschen.
- Angular 22 verlangt Node `^22.22.3 || ^24.15.0 || >=26`. Das Dockerfile nutzt `node:24-alpine`.
- Angular 22 verlangt TypeScript `>=6.0 <6.1`.
- TypeScript 6 deprecatet `moduleResolution: node` und `baseUrl`. Im Basis-tsconfig jetzt `bundler`, die Bibliothek `shared-types` nutzt `nodenext`.
- Die Migration hat `provideHttpClient(withXhr())` ergänzt, damit das bisherige XHR-Verhalten bleibt.
- Jest 30 / jsdom: `window.location` ist nicht mehr überschreibbar. `jest-preset-angular` 17 nutzt `setupZoneTestEnv({...})` statt `globalThis.ngJest`.
- angular-eslint 22 setzt neue Standards: OnPush, Built-in-Control-Flow, keine Output-Namen wie DOM-Events, `<label>` braucht ein Control.

### 6.4 Feature-Vorschläge

Siehe Abschnitt 4. Die Liste ist unverändert. Keines davon ist umgesetzt. Der größte Hebel ist **Audit-Log** (Compliance) und **Token-Scopes** (Least Privilege für CI).

---

*Diese Datei wird nach jedem Schritt aktualisiert.*

# WS-03 T9: Lasttest KI-Gateway (`company-mcp/perf/`)

Ziel laut [WS-03](../sdlc-plattform/specs/03-ki-gateway.md) (Risiko Latenz / T9):
- **50 parallele Clients** gegen `POST /llm/v1/chat/completions` mit WireMock als vorgelagertem Modell-Anbieter.
- **Akzeptanzgrenze:** Median-Aufschlag (`p50(Gateway) - p50(WireMock direkt)`) **< 30 ms** bei **0 Fehlern**.

## Ausführung

### 1. Selbstständiger Maven-Benchmark (ohne k6-Installation, mit Testcontainers + WireMock)
```bash
mvn -B -f backend/pom.xml -Dtest=GatewayLatencyBenchmarkTest test
```
Der Test startet das echte Spring-Boot-Gateway gegen PostgreSQL (Testcontainers) und einen WireMock-Anbieter, fährt 50 parallele Clients (Warm-up + 500 gemessene Requests direkt gegen WireMock und 500 gemessene Requests über das Gateway), prüft `errors == 0` und `medianOverheadMs < 30.0` und schreibt die Messwerte nach `perf/BERICHT.md`.

### Ledger-Modus (`gateway.ledger.warten-auf-commit`)
- **`false` (Standard, `GATEWAY_LEDGER_WAIT_FOR_COMMIT=false`):** Ein dedizierter Schreiber-Thread bündelt Kostenzeilen in Batches je Mandant; Anfragen warten nicht auf den DB-Commit (Median-Aufschlag **~20,8 ms < 30 ms**, `0` Fehler). Beim geordneten Herunterfahren (`@PreDestroy`) werden ausstehende Zeilen noch geschrieben.
- **`true` (`GATEWAY_LEDGER_WAIT_FOR_COMMIT=true`):** Haltbarkeit vor Latenz – jede Anfrage wartet auf den Group-Commit ihrer Kostenzeile (4 parallele Schreiber; verifiziert durch `LedgerDurabilityIntegrationTest`, Median-Aufschlag ca. 30–40 ms).

### 2. Optional mit k6 gegen eine laufende Instanz
```bash
k6 run \
  -e GATEWAY_URL=http://localhost:8080 \
  -e DIRECT_URL=http://localhost:8089 \
  -e SERVICE_TOKEN=test-service-token \
  -e TENANT_ID=a1a1a1a1-0000-4000-8000-000000000001 \
  perf/gateway-load.js
```

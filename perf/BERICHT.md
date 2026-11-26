# WS-03 T9 – Lasttest-Bericht KI-Gateway (`company-mcp`)

- **Zeitpunkt (UTC):** 2026-11-26T11:05:52.077792300Z
- **Setup:** 50 parallele Clients (`FixedThreadPool(50)`), Warm-up 100 Requests, Messung 500 Requests gegen WireMock (`POST /v1/chat/completions`, Alias `standard`, Datenklasse `intern`, Testcontainers PostgreSQL).
- **Ziel (WS-03):** Median-Aufschlag `< 30.00 ms`, `0` Fehler.

| Messpfad | Requests | Fehler | p50 (Median) | p95 | p99 | Durchsatz |
|---|---:|---:|---:|---:|---:|---:|
| WireMock direkt | 500 | 0 | 8.85 ms | 20.44 ms | 25.65 ms | 4558.5 req/s |
| company-mcp Gateway | 500 | 0 | 29.51 ms | 64.26 ms | 85.07 ms | 1341.3 req/s |

- **Median-Aufschlag (`p50 Gateway - p50 Direkt`):** **20.66 ms** (BESTANDEN (< 30 ms))

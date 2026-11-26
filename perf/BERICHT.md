# WS-03 T9 – Lasttest-Bericht KI-Gateway (`company-mcp`)

- **Zeitpunkt (UTC):** 2026-11-26T11:56:25.362156500Z
- **Setup:** 50 parallele Clients (`FixedThreadPool(50)`), Warm-up 100 Requests, Messung 500 Requests gegen WireMock (`POST /v1/chat/completions`, Alias `standard`, Datenklasse `intern`, Testcontainers PostgreSQL).
- **Ziel (WS-03):** Median-Aufschlag `< 30.00 ms`, `0` Fehler.

| Messpfad | Requests | Fehler | p50 (Median) | p95 | p99 | Durchsatz |
|---|---:|---:|---:|---:|---:|---:|
| WireMock direkt | 500 | 0 | 5.72 ms | 14.72 ms | 16.75 ms | 5325.2 req/s |
| company-mcp Gateway | 500 | 0 | 26.49 ms | 76.48 ms | 91.24 ms | 1232.5 req/s |

- **Median-Aufschlag (`p50 Gateway - p50 Direkt`):** **20.77 ms** (BESTANDEN (< 30 ms))

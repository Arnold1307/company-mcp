# WS-03 T9 – Lasttest-Bericht KI-Gateway (`company-mcp`)

- **Zeitpunkt (UTC):** 2026-11-25T20:55:49.940954300Z
- **Setup:** 50 parallele Clients (`FixedThreadPool(50)`), Warm-up 100 Requests, Messung 500 Requests gegen WireMock (`POST /v1/chat/completions`, Alias `standard`, Datenklasse `intern`, Testcontainers PostgreSQL).
- **Ziel (WS-03):** Median-Aufschlag `< 30.00 ms`, `0` Fehler.

| Messpfad | Requests | Fehler | p50 (Median) | p95 | p99 | Durchsatz |
|---|---:|---:|---:|---:|---:|---:|
| WireMock direkt | 500 | 0 | 7.64 ms | 25.29 ms | 31.49 ms | 3919.1 req/s |
| company-mcp Gateway | 500 | 0 | 55.67 ms | 129.16 ms | 155.47 ms | 753.6 req/s |

- **Median-Aufschlag (`p50 Gateway - p50 Direkt`):** **48.04 ms** (NICHT BESTANDEN)

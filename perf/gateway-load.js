// WS-03 T9: Lasttest gegen company-mcp /llm/v1/chat/completions (50 parallele Clients).
// Aufruf (bei laufendem company-mcp + WireMock):
//   k6 run -e GATEWAY_URL=http://localhost:8080 -e DIRECT_URL=http://localhost:8089 \
//          -e SERVICE_TOKEN=test-service-token -e TENANT_ID=a1a1a1a1-0000-4000-8000-000000000001 \
//          perf/gateway-load.js
import http from 'k6/http';
import { check } from 'k6';
import { Trend, Rate } from 'k6/metrics';

const gatewayDuration = new Trend('gateway_duration', true);
const directDuration = new Trend('direct_duration', true);
const errorRate = new Rate('gateway_errors');

export const options = {
  scenarios: {
    direct_baseline: {
      executor: 'constant-vus',
      vus: 50,
      duration: '10s',
      exec: 'callDirect',
      startTime: '0s',
    },
    gateway_load: {
      executor: 'constant-vus',
      vus: 50,
      duration: '20s',
      exec: 'callGateway',
      startTime: '12s',
    },
  },
  thresholds: {
    gateway_errors: ['rate==0'],
    // Ziel laut WS-03: Median-Aufschlag < 30 ms (bei WireMock ohne kuenstliche Verzoegerung entspricht das p(50) < 30 ms).
    gateway_duration: ['p(50)<30'],
  },
};

const GATEWAY_URL = __ENV.GATEWAY_URL || 'http://localhost:8080';
const DIRECT_URL = __ENV.DIRECT_URL || 'http://localhost:8089';
const SERVICE_TOKEN = __ENV.SERVICE_TOKEN || 'test-service-token';
const TENANT_ID = __ENV.TENANT_ID || 'a1a1a1a1-0000-4000-8000-000000000001';

const PAYLOAD = JSON.stringify({
  model: 'standard',
  messages: [{ role: 'user', content: 'ping' }],
});

export function callDirect() {
  const res = http.post(`${DIRECT_URL}/v1/chat/completions`, PAYLOAD, {
    headers: { 'Content-Type': 'application/json' },
  });
  directDuration.add(res.timings.duration);
  check(res, { 'direct 200': (r) => r.status === 200 });
}

export function callGateway() {
  const res = http.post(`${GATEWAY_URL}/llm/v1/chat/completions`, PAYLOAD, {
    headers: {
      'Content-Type': 'application/json',
      'X-Company-Mcp-Token': SERVICE_TOKEN,
      'X-SDLC-Tenant-Id': TENANT_ID,
      'X-SDLC-Data-Class': 'intern',
      'X-SDLC-Source-System': 'perf-k6',
    },
  });
  gatewayDuration.add(res.timings.duration);
  const ok = check(res, { 'gateway 200': (r) => r.status === 200 });
  errorRate.add(!ok);
}

package de.papplic.ccr.gateway;

import com.github.tomakehurst.wiremock.junit5.WireMockExtension;
import de.papplic.ccr.BaseIntegrationTest;
import de.papplic.ccr.TestSeeds;
import de.papplic.ccr.portal.ServiceTokenGuard;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.core.WireMockConfiguration.wireMockConfig;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * WS-03 T9: Lasttest mit 50 parallelen Clients gegen WireMock.
 * Misst den Median-Aufschlag (p50 Gateway - p50 WireMock direkt) und prueft < 30 ms.
 * Laeuft nur auf Anforderung, damit der Standard-Testlauf nicht an der Latenzgrenze scheitert:
 * mvn test -Dtest=GatewayLatencyBenchmarkTest -Dgateway.benchmark=true
 */
@EnabledIfSystemProperty(named = "gateway.benchmark", matches = "true")
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
                "spring.jpa.show-sql=false",
                "logging.level.de.papplic.ccr.gateway=WARN"
        })
class GatewayLatencyBenchmarkTest extends BaseIntegrationTest {

    private static final int CONCURRENCY = 50;
    private static final int WARMUP_REQUESTS = 100;
    private static final int MEASURED_REQUESTS = 500;
    private static final double MAX_MEDIAN_OVERHEAD_MS = 30.0;

    @RegisterExtension
    static WireMockExtension openaiMock = WireMockExtension.newInstance()
            .options(wireMockConfig().dynamicPort().containerThreads(128))
            .build();

    @DynamicPropertySource
    static void providerUrls(DynamicPropertyRegistry registry) {
        registry.add("gateway.providers.base-urls.OpenAI", openaiMock::baseUrl);
        registry.add("gateway.providers.base-urls.openai", openaiMock::baseUrl);
    }

    @LocalServerPort
    private int port;

    @Test
    void fiftyParallelClients_medianOverheadUnder30ms() throws Exception {
        openaiMock.stubFor(post(urlEqualTo("/v1/chat/completions"))
                .willReturn(aResponse()
                        .withStatus(200)
                        .withHeader("Content-Type", "application/json")
                        .withBody("""
                                {"id":"bench-1","object":"chat.completion","created":1,"model":"gpt-4o",
                                 "choices":[{"index":0,"message":{"role":"assistant","content":"ok"},"finish_reason":"stop"}],
                                 "usage":{"prompt_tokens":12,"completion_tokens":4,"total_tokens":16}}
                                """)));

        String payload = """
                {"model":"standard","messages":[{"role":"user","content":"ping"}]}
                """;
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .build();

        URI directUri = URI.create(openaiMock.baseUrl() + "/v1/chat/completions");
        URI gatewayUri = URI.create("http://127.0.0.1:" + port + "/llm/v1/chat/completions");

        // Warm-up (JIT, HTTP connection pool, DB pool)
        runBatch(client, directUri, payload, false, WARMUP_REQUESTS);
        runBatch(client, gatewayUri, payload, true, WARMUP_REQUESTS);

        // Measured runs with 50 parallel clients
        BatchResult direct = runBatch(client, directUri, payload, false, MEASURED_REQUESTS);
        BatchResult gateway = runBatch(client, gatewayUri, payload, true, MEASURED_REQUESTS);

        double medianOverheadMs = gateway.p50Ms() - direct.p50Ms();
        writeReport(direct, gateway, medianOverheadMs);

        assertThat(direct.errors()).as("Direct WireMock errors").isZero();
        assertThat(gateway.errors()).as("Gateway errors").isZero();
        assertThat(medianOverheadMs)
                .as("Median gateway overhead (p50 gateway %.2f ms - p50 direct %.2f ms)", gateway.p50Ms(), direct.p50Ms())
                .isLessThan(MAX_MEDIAN_OVERHEAD_MS);
    }

    private BatchResult runBatch(HttpClient client, URI uri, String payload, boolean isGateway, int totalRequests)
            throws Exception {
        double[] latenciesMs = new double[totalRequests];
        AtomicInteger errors = new AtomicInteger();
        AtomicInteger nextIndex = new AtomicInteger();

        long batchStart = System.nanoTime();
        try (ExecutorService pool = Executors.newFixedThreadPool(CONCURRENCY)) {
            List<Callable<Void>> workers = new ArrayList<>(CONCURRENCY);
            for (int w = 0; w < CONCURRENCY; w++) {
                workers.add(() -> {
                    int idx;
                    while ((idx = nextIndex.getAndIncrement()) < totalRequests) {
                        HttpRequest.Builder req = HttpRequest.newBuilder(uri)
                                .timeout(Duration.ofSeconds(10))
                                .header("Content-Type", "application/json");
                        if (isGateway) {
                            req.header(ServiceTokenGuard.HEADER, "test-service-token")
                                    .header(ChatCompletionsController.HEADER_TENANT, TestSeeds.TENANT_PAPPLIC.toString())
                                    .header(ChatCompletionsController.HEADER_DATA_CLASS, "intern")
                                    .header("X-SDLC-Source-System", "perf-benchmark");
                        }
                        long t0 = System.nanoTime();
                        try {
                            HttpResponse<String> resp = client.send(
                                    req.POST(HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8)).build(),
                                    HttpResponse.BodyHandlers.ofString());
                            if (resp.statusCode() != 200) {
                                errors.incrementAndGet();
                            }
                        } catch (Exception e) {
                            errors.incrementAndGet();
                        }
                        latenciesMs[idx] = (System.nanoTime() - t0) / 1_000_000.0;
                    }
                    return null;
                });
            }
            for (Future<Void> f : pool.invokeAll(workers)) {
                f.get();
            }
        }
        double totalSeconds = (System.nanoTime() - batchStart) / 1_000_000_000.0;
        Arrays.sort(latenciesMs);
        return new BatchResult(
                totalRequests,
                errors.get(),
                percentile(latenciesMs, 50),
                percentile(latenciesMs, 95),
                percentile(latenciesMs, 99),
                totalRequests / Math.max(totalSeconds, 0.001));
    }

    private static double percentile(double[] sorted, int pct) {
        int index = Math.min(sorted.length - 1, Math.max(0, (int) Math.ceil((pct / 100.0) * sorted.length) - 1));
        return sorted[index];
    }

    private static void writeReport(BatchResult direct, BatchResult gateway, double medianOverheadMs) throws Exception {
        Path report = Path.of("..").resolve("perf").resolve("BERICHT.md").normalize();
        if (!Files.isDirectory(report.getParent())) {
            Files.createDirectories(report.getParent());
        }
        String md = String.format(Locale.US, """
                # WS-03 T9 – Lasttest-Bericht KI-Gateway (`company-mcp`)

                - **Zeitpunkt (UTC):** %s
                - **Setup:** 50 parallele Clients (`FixedThreadPool(50)`), Warm-up %d Requests, Messung %d Requests gegen WireMock (`POST /v1/chat/completions`, Alias `standard`, Datenklasse `intern`, Testcontainers PostgreSQL).
                - **Ziel (WS-03):** Median-Aufschlag `< 30.00 ms`, `0` Fehler.

                | Messpfad | Requests | Fehler | p50 (Median) | p95 | p99 | Durchsatz |
                |---|---:|---:|---:|---:|---:|---:|
                | WireMock direkt | %d | %d | %.2f ms | %.2f ms | %.2f ms | %.1f req/s |
                | company-mcp Gateway | %d | %d | %.2f ms | %.2f ms | %.2f ms | %.1f req/s |

                - **Median-Aufschlag (`p50 Gateway - p50 Direkt`):** **%.2f ms** (%s)
                """,
                Instant.now(),
                WARMUP_REQUESTS,
                MEASURED_REQUESTS,
                direct.requests(), direct.errors(), direct.p50Ms(), direct.p95Ms(), direct.p99Ms(), direct.rps(),
                gateway.requests(), gateway.errors(), gateway.p50Ms(), gateway.p95Ms(), gateway.p99Ms(), gateway.rps(),
                medianOverheadMs,
                medianOverheadMs < MAX_MEDIAN_OVERHEAD_MS && gateway.errors() == 0 ? "BESTANDEN (< 30 ms)" : "NICHT BESTANDEN");
        Files.writeString(report, md, StandardCharsets.UTF_8);
    }

    private record BatchResult(int requests, int errors, double p50Ms, double p95Ms, double p99Ms, double rps) {}
}

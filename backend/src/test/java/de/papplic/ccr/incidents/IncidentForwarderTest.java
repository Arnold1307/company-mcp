package de.papplic.ccr.incidents;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/** Forwarding to ai-learning and SpecLab against a local HTTP server. */
class IncidentForwarderTest {

    private static final UUID TENANT = UUID.fromString("a1a1a1a1-0000-4000-8000-000000000001");
    private static final String TRACE_ID = "0123456789abcdef0123456789abcdef";

    private final ObjectMapper mapper = JsonMapper.builder().build();
    private final Map<String, String> lastHeaders = new ConcurrentHashMap<>();
    private final Map<String, String> lastBody = new ConcurrentHashMap<>();
    private final AtomicInteger status = new AtomicInteger(202);
    private HttpServer server;
    private String baseUrl;

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.getRequestHeaders().forEach((k, v) -> lastHeaders.put(k.toLowerCase(), v.getFirst()));
            lastBody.put(exchange.getRequestURI().getPath(),
                    new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            exchange.sendResponseHeaders(status.get(), -1);
            exchange.close();
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    private IncidentForwarder forwarder(String aiUrl, String specLabUrl) {
        return new IncidentForwarder(mapper, HttpClient.newHttpClient(),
                aiUrl, " ai-token ", specLabUrl, "spec-token");
    }

    private static PersistedIncident incident(String releaseId, String specRef) {
        return new PersistedIncident(UUID.randomUUID(), "INC-1", "high", "checkout",
                releaseId, "Ausfall", "Timeout", List.of("Retry begrenzen"), specRef);
    }

    @Test
    void unconfiguredTargetsAreSkipped() {
        IncidentForwarder f = forwarder("", null);

        assertThat(f.forwardToAiLearning(TENANT, incident(null, null), TRACE_ID)).isEqualTo("SKIPPED");
        assertThat(f.forwardHintToSpecLab("spec/a", incident(null, null), TRACE_ID)).isEqualTo("SKIPPED");
        assertThat(lastBody).isEmpty();
    }

    @Test
    void specLabIsSkippedWithoutSpecRef() {
        IncidentForwarder f = forwarder("", baseUrl + "/speclab");

        assertThat(f.forwardHintToSpecLab(" ", incident(null, null), null)).isEqualTo("SKIPPED");
        assertThat(lastBody).isEmpty();
    }

    @Test
    void aiLearningGetsPayloadTokenTenantAndTraceparent() {
        IncidentForwarder f = forwarder(baseUrl + "/ai", "");

        String result = f.forwardToAiLearning(TENANT, incident("rel-7", "spec/a"), TRACE_ID);

        assertThat(result).isEqualTo("SENT");
        assertThat(lastHeaders)
                .containsEntry("x-incident-token", "ai-token")
                .containsEntry("x-sdlc-tenant-id", TENANT.toString())
                .containsEntry("content-type", "application/json");
        assertThat(lastHeaders.get("traceparent")).matches("00-" + TRACE_ID + "-[0-9a-f]{16}-01");
        JsonNode body = mapper.readTree(lastBody.get("/ai"));
        assertThat(body.path("incidentId").stringValue()).isEqualTo("INC-1");
        assertThat(body.path("betroffenerDienst").stringValue()).isEqualTo("checkout");
        assertThat(body.path("releaseId").stringValue()).isEqualTo("rel-7");
        assertThat(body.path("specRef").stringValue()).isEqualTo("spec/a");
        assertThat(body.path("lehren").get(0).stringValue()).isEqualTo("Retry begrenzen");
    }

    @Test
    void aiLearningOmitsOptionalFieldsAndInvalidTrace() {
        IncidentForwarder f = forwarder(baseUrl + "/ai", "");

        f.forwardToAiLearning(TENANT, incident(null, null), "not-a-trace");

        JsonNode body = mapper.readTree(lastBody.get("/ai"));
        assertThat(body.has("releaseId")).isFalse();
        assertThat(body.has("specRef")).isFalse();
        assertThat(lastHeaders).doesNotContainKey("traceparent");
    }

    @Test
    void specLabGetsHintWithoutTenantHeader() {
        IncidentForwarder f = forwarder("", baseUrl + "/speclab");

        String result = f.forwardHintToSpecLab("spec/b", incident("rel-7", null), null);

        assertThat(result).isEqualTo("SENT");
        assertThat(lastHeaders)
                .containsEntry("x-speclab-incident-token", "spec-token")
                .doesNotContainKey("x-sdlc-tenant-id");
        assertThat(mapper.readTree(lastBody.get("/speclab")).path("specRef").stringValue()).isEqualTo("spec/b");
    }

    @Test
    void non2xxAndUnreachableTargetsReportFailed() {
        status.set(500);
        assertThat(forwarder(baseUrl + "/ai", "").forwardToAiLearning(TENANT, incident(null, null), null))
                .isEqualTo("FAILED");

        server.stop(0);
        assertThat(forwarder(baseUrl + "/ai", "").forwardToAiLearning(TENANT, incident(null, null), null))
                .isEqualTo("FAILED");
    }
}

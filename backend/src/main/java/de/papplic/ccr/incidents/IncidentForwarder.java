package de.papplic.ccr.incidents;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Fault-tolerant forwarding of closed incidents to {@code ai-learning} and of spec hints to
 * {@code SpecLab}. Each call returns a status for {@code tpr_incident_record}:
 * {@code SKIPPED} (target not configured), {@code SENT} (2xx) or {@code FAILED} (anything else).
 * Never throws.
 */
@Slf4j
@Component
class IncidentForwarder {

    static final String SKIPPED = "SKIPPED";
    static final String SENT = "SENT";
    static final String FAILED = "FAILED";

    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private final ObjectMapper objectMapper;
    private final HttpClient http;
    private final String aiLearningUrl;
    private final String aiLearningToken;
    private final String speclabUrl;
    private final String speclabToken;

    @Autowired
    IncidentForwarder(
            ObjectMapper objectMapper,
            @Value("${company-mcp.incidents.ai-learning-url:}") String aiLearningUrl,
            @Value("${company-mcp.incidents.ai-learning-token:}") String aiLearningToken,
            @Value("${company-mcp.incidents.speclab-url:}") String speclabUrl,
            @Value("${company-mcp.incidents.speclab-token:}") String speclabToken) {
        this(objectMapper, HttpClient.newBuilder().connectTimeout(TIMEOUT).build(),
                aiLearningUrl, aiLearningToken, speclabUrl, speclabToken);
    }

    IncidentForwarder(
            ObjectMapper objectMapper,
            HttpClient http,
            String aiLearningUrl,
            String aiLearningToken,
            String speclabUrl,
            String speclabToken) {
        this.objectMapper = objectMapper;
        this.http = http;
        this.aiLearningUrl = strip(aiLearningUrl);
        this.aiLearningToken = strip(aiLearningToken);
        this.speclabUrl = strip(speclabUrl);
        this.speclabToken = strip(speclabToken);
    }

    String forwardToAiLearning(UUID tenantId, PersistedIncident incident, String traceId) {
        if (aiLearningUrl.isBlank()) {
            return SKIPPED;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("incidentId", incident.incidentId());
        body.put("severity", incident.severity());
        body.put("summary", incident.summary());
        body.put("ursache", incident.ursache());
        body.put("lehren", incident.lehren());
        body.put("betroffenerDienst", incident.serviceName());
        if (incident.releaseId() != null) {
            body.put("releaseId", incident.releaseId());
        }
        if (incident.explicitSpecRef() != null) {
            body.put("specRef", incident.explicitSpecRef());
        }
        return postJson(aiLearningUrl, body, "X-Incident-Token", aiLearningToken, tenantId.toString(), traceId);
    }

    String forwardHintToSpecLab(String specRef, PersistedIncident incident, String traceId) {
        if (speclabUrl.isBlank() || specRef == null || specRef.isBlank()) {
            return SKIPPED;
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("specRef", specRef);
        body.put("incidentId", incident.incidentId());
        body.put("severity", incident.severity());
        body.put("summary", incident.summary());
        body.put("ursache", incident.ursache());
        body.put("lehren", incident.lehren());
        body.put("betroffenerDienst", incident.serviceName());
        if (incident.releaseId() != null) {
            body.put("releaseId", incident.releaseId());
        }
        return postJson(speclabUrl, body, "X-SpecLab-Incident-Token", speclabToken, null, traceId);
    }

    private String postJson(
            String url,
            Map<String, Object> body,
            String tokenHeader,
            String tokenValue,
            String tenantId,
            String traceId) {
        try {
            byte[] json = objectMapper.writeValueAsBytes(body);
            HttpRequest.Builder req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(TIMEOUT)
                    .header("Content-Type", "application/json");
            if (tokenValue != null && !tokenValue.isBlank()) {
                req.header(tokenHeader, tokenValue);
            }
            if (tenantId != null && !tenantId.isBlank()) {
                req.header("X-SDLC-Tenant-Id", tenantId);
            }
            if (traceId != null && traceId.matches("^[0-9a-f]{32}$")) {
                String spanId = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
                req.header("traceparent", "00-" + traceId + "-" + spanId + "-01");
            }
            HttpResponse<Void> resp = http.send(
                    req.POST(HttpRequest.BodyPublishers.ofByteArray(json)).build(),
                    HttpResponse.BodyHandlers.discarding());
            return resp.statusCode() >= 200 && resp.statusCode() < 300 ? SENT : FAILED;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            log.warn("Incident-Weiterleitung an {} unterbrochen", url);
            return FAILED;
        } catch (Exception e) {
            log.warn("Incident-Weiterleitung an {} fehlgeschlagen ({})", url, e.getClass().getSimpleName());
            return FAILED;
        }
    }

    private static String strip(String value) {
        return value == null ? "" : value.strip();
    }
}

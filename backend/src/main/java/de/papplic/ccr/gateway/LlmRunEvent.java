package de.papplic.ccr.gateway;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * In-memory {@code sdlc-event/v1} envelope for type {@code llm.run} (WS-03 T4 / A-5).
 * WS-06 will persist these via the event outbox; until then the buffer holds them for
 * local consumers and tests.
 */
public record LlmRunEvent(
        UUID eventId,
        String eventType,
        String occurredAt,
        String traceId,
        Map<String, String> source,
        Map<String, Object> payload
) {
    public static final String TYPE = "llm.run";
    public static final String SYSTEM = "company-mcp";

    public LlmRunEvent {
        if (eventId == null) {
            throw new IllegalArgumentException("eventId fehlt");
        }
        if (!TYPE.equals(eventType)) {
            throw new IllegalArgumentException("eventType muss llm.run sein");
        }
        if (traceId == null || !traceId.matches("^[0-9a-f]{32}$")) {
            throw new IllegalArgumentException("traceId muss 32 Hex-Kleinbuchstaben sein");
        }
        if (source == null || source.get("system") == null || source.get("instance") == null) {
            throw new IllegalArgumentException("source.system und source.instance fehlen");
        }
        if (payload == null) {
            throw new IllegalArgumentException("payload fehlt");
        }
        source = Map.copyOf(source);
        payload = Collections.unmodifiableMap(new LinkedHashMap<>(payload));
    }

    /** Schema-shaped map for JSON serialization / WS-06 handoff. */
    public Map<String, Object> asEnvelope() {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("event_id", eventId.toString());
        envelope.put("event_type", eventType);
        envelope.put("occurred_at", occurredAt);
        envelope.put("trace_id", traceId);
        envelope.put("source", Map.copyOf(source));
        envelope.put("payload", payload);
        return envelope;
    }

    static LlmRunEvent fromLedger(GatewayLedgerRecord row, String instanceId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("run_id", row.runId().toString());
        payload.put("tenant_id", row.tenantId().toString());
        payload.put("lauf_ref", row.laufRef());
        payload.put("source_system", row.sourceSystem());
        payload.put("alias", row.alias());
        payload.put("model_id", row.modelId());
        payload.put("data_classification", row.dataClassification());
        payload.put("trace_id", row.traceId());
        if (row.specRef() != null) {
            payload.put("spec_ref", row.specRef());
        }
        if (row.taskRef() != null) {
            payload.put("task_ref", row.taskRef());
        }
        if (row.promptSha256() != null) {
            payload.put("prompt_sha256", row.promptSha256());
        }
        payload.put("fallback_used", row.fallbackUsed());
        payload.put("prompt_tokens", row.promptTokens());
        payload.put("completion_tokens", row.completionTokens());
        if (row.costEur() != null) {
            payload.put("cost_eur", row.costEur().toPlainString());
        }
        payload.put("duration_ms", row.durationMs());
        payload.put("status", row.status());
        // Explicitly no prompt/response plaintext keys.
        return new LlmRunEvent(
                UUID.randomUUID(),
                TYPE,
                row.createdAt().toString(),
                row.traceId(),
                Map.of("system", SYSTEM, "instance", instanceId == null || instanceId.isBlank() ? "gateway" : instanceId),
                payload);
    }
}

package de.papplic.ccr.gateway;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class LedgerSupportTest {

    @Test
    void promptHasher_isStableAndNeverReturnsPlaintext() {
        List<OpenAiChatMessage> messages = List.of(
                new OpenAiChatMessage("user", "secret PII content", null, null, null));
        String first = PromptHasher.sha256Messages(messages);
        String second = PromptHasher.sha256Messages(messages);
        assertThat(first).isEqualTo(second);
        assertThat(first).matches("^[a-f0-9]{64}$");
        assertThat(first).doesNotContain("secret");
        assertThat(first).doesNotContain("PII");
    }

    @Test
    void traceIds_fromTraceparent() {
        String id = TraceIds.resolve("00-4bf92f3577b34da6a3ce929d0e0e4736-00f067aa0ba902b7-01", null);
        assertThat(id).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
    }

    @Test
    void traceIds_fromHeaderOrRandom() {
        assertThat(TraceIds.resolve(null, "aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa"))
                .isEqualTo("aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa");
        assertThat(TraceIds.resolve(null, null)).matches("^[0-9a-f]{32}$");
    }

    @Test
    void tokenCost_positiveWhenTokensPresent() {
        assertThat(TokenCostEstimator.estimate(3, 1)).isGreaterThan(BigDecimal.ZERO);
        assertThat(TokenCostEstimator.estimate(0, 0)).isEqualByComparingTo("0.0000");
    }

    @Test
    void llmRunEvent_envelopeMatchesSchemaShapeWithoutPlaintext() {
        UUID runId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();
        GatewayLedgerRecord row = new GatewayLedgerRecord(
                runId,
                tenantId,
                runId.toString(),
                "speclab",
                "gruendlich",
                "claude-3-5-sonnet",
                "INTERNAL",
                "4bf92f3577b34da6a3ce929d0e0e4736",
                "spec-demo",
                "task-1",
                "a".repeat(64),
                false,
                10,
                5,
                new BigDecimal("0.0010"),
                42,
                "OK",
                Instant.parse("2026-11-10T12:00:00Z"));

        LlmRunEvent event = LlmRunEvent.fromLedger(row, "gateway-test");
        Map<String, Object> envelope = event.asEnvelope();

        assertThat(envelope.get("event_type")).isEqualTo("llm.run");
        assertThat(envelope.get("trace_id")).isEqualTo("4bf92f3577b34da6a3ce929d0e0e4736");
        assertThat(envelope.get("event_id").toString()).matches(
                "^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$");
        @SuppressWarnings("unchecked")
        Map<String, String> source = (Map<String, String>) envelope.get("source");
        assertThat(source).containsEntry("system", "company-mcp").containsKey("instance");
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) envelope.get("payload");
        assertThat(payload).containsEntry("source_system", "speclab")
                .containsEntry("alias", "gruendlich")
                .containsEntry("model_id", "claude-3-5-sonnet")
                .containsEntry("prompt_sha256", "a".repeat(64))
                .doesNotContainKeys("prompt", "response", "messages", "content");
        assertThat(payload.get("cost_eur").toString()).isEqualTo("0.0010");
    }

    @Test
    void llmRunEvent_asEnvelopeAllowsNullOptionalFields() {
        GatewayLedgerRecord row = new GatewayLedgerRecord(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "lauf-nulls",
                "speclab",
                "standard",
                "demo-model",
                "INTERNAL",
                "4bf92f3577b34da6a3ce929d0e0e4736",
                null,
                null,
                null,
                false,
                5,
                2,
                null,
                15,
                "OK",
                Instant.parse("2026-11-25T12:00:00Z"));

        Map<String, Object> envelope = LlmRunEvent.fromLedger(row, "gateway-test").asEnvelope();
        assertThat(envelope.get("event_type")).isEqualTo("llm.run");
        @SuppressWarnings("unchecked")
        Map<String, Object> payload = (Map<String, Object>) envelope.get("payload");
        assertThat(payload).doesNotContainKeys("spec_ref", "task_ref", "prompt_sha256", "cost_eur");
        assertThat(payload).containsEntry("alias", "standard");
    }
}

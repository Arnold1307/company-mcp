package de.papplic.ccr.gateway;

import de.papplic.ccr.evidence.EventStoreService;
import de.sdlc.contracts.events.Receipt;
import de.sdlc.contracts.events.ReceiptStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Stores {@code model.changed} in the event store when an alias points at a different model (WS-03 T10 / AK-4).
 * Must be called inside the alias transaction so a rejected envelope rolls the retarget back.
 */
@Component
public class ModelChangedPublisher {

    public static final String TYPE = "model.changed";

    private final EventStoreService eventStoreService;
    private final ObjectMapper objectMapper;
    private final ModelChangedEventBuffer buffer;
    private final String instanceId;

    public ModelChangedPublisher(
            EventStoreService eventStoreService,
            ObjectMapper objectMapper,
            ModelChangedEventBuffer buffer,
            @Value("${gateway.instance-id:gateway-1}") String instanceId) {
        this.eventStoreService = eventStoreService;
        this.objectMapper = objectMapper;
        this.buffer = buffer;
        this.instanceId = instanceId == null || instanceId.isBlank() ? "gateway-1" : instanceId;
    }

    /**
     * Inserts the envelope in the current transaction. Returns it so the caller can
     * {@link #remember(Map)} only after that transaction commits.
     */
    public Map<String, Object> persist(
            UUID tenantId,
            String alias,
            String dataClassification,
            String oldModelId,
            String newModelId) {
        Map<String, Object> envelope = envelope(tenantId, alias, dataClassification, oldModelId, newModelId);
        Receipt receipt = eventStoreService.submit(tenantId, objectMapper.valueToTree(envelope));
        if (receipt.status() != ReceiptStatus.ACCEPTED) {
            throw new IllegalStateException("model.changed nicht gespeichert: " + receipt.reason());
        }
        return envelope;
    }

    public void remember(Map<String, Object> envelope) {
        buffer.offer(envelope);
    }

    private Map<String, Object> envelope(
            UUID tenantId,
            String alias,
            String dataClassification,
            String oldModelId,
            String newModelId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tenant_id", tenantId.toString());
        payload.put("alias", alias);
        payload.put("data_classification", dataClassification);
        payload.put("old_model_id", oldModelId);
        payload.put("new_model_id", newModelId);

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("event_id", UUID.randomUUID().toString());
        envelope.put("event_type", TYPE);
        envelope.put("occurred_at", Instant.now().toString());
        envelope.put("trace_id", TraceIds.random());
        envelope.put("source", Map.of("system", "company-mcp", "instance", instanceId));
        envelope.put("payload", payload);
        return envelope;
    }
}

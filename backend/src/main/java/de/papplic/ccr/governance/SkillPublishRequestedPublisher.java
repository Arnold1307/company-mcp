package de.papplic.ccr.governance;

import de.papplic.ccr.common.events.GovernanceEvents.SubmissionSubmitted;
import de.papplic.ccr.evidence.EventStoreService;
import de.sdlc.contracts.events.Receipt;
import de.sdlc.contracts.events.ReceiptStatus;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;
import tools.jackson.databind.ObjectMapper;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Publiziert {@code skill.publish_requested} im Ereignisspeicher, sobald eine Skill-Einreichung
 * zur Freigabe eingereicht wurde (WS-11 / Event Registry).
 */
@Slf4j
@Component
public class SkillPublishRequestedPublisher {

    public static final String TYPE = "skill.publish_requested";

    private final EventStoreService eventStoreService;
    private final ObjectMapper objectMapper;
    private final String instanceId;

    public SkillPublishRequestedPublisher(
            EventStoreService eventStoreService,
            ObjectMapper objectMapper,
            @Value("${gateway.instance-id:company-mcp-1}") String instanceId) {
        this.eventStoreService = eventStoreService;
        this.objectMapper = objectMapper;
        this.instanceId = instanceId == null || instanceId.isBlank() ? "company-mcp-1" : instanceId.trim();
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onSubmissionSubmitted(SubmissionSubmitted event) {
        if (event == null || event.tenantId() == null) {
            return;
        }
        try {
            Map<String, Object> envelope = envelope(event);
            Receipt receipt = eventStoreService.submit(event.tenantId(), objectMapper.valueToTree(envelope));
            if (receipt.status() != ReceiptStatus.ACCEPTED) {
                log.warn("skill.publish_requested nicht akzeptiert ({}): submissionKey={}",
                        receipt.reason(), event.submissionKey());
            }
        } catch (RuntimeException e) {
            log.warn("skill.publish_requested Publizierung fehlgeschlagen für {}: {}",
                    event.submissionKey(), e.getMessage());
        }
    }

    private Map<String, Object> envelope(SubmissionSubmitted event) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("tenant_id", event.tenantId().toString());
        payload.put("submission_id", safeString(event.submissionId() != null ? event.submissionId().toString() : null, "unknown"));
        payload.put("submission_key", safeString(event.submissionKey(), "unknown"));
        payload.put("skill_name", safeString(event.skillName(), "unknown"));
        payload.put("proposed_version", safeString(event.proposedVersion(), "0.0.0"));
        payload.put("author_id", safeString(event.authorId() != null ? event.authorId().toString() : null, "system"));

        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("event_id", UUID.randomUUID().toString());
        envelope.put("event_type", TYPE);
        envelope.put("occurred_at", Instant.now().toString());
        envelope.put("trace_id", UUID.randomUUID().toString().replace("-", "").toLowerCase(Locale.ROOT));
        envelope.put("source", Map.of("system", "company-mcp", "instance", instanceId));
        envelope.put("payload", payload);
        return envelope;
    }

    private static String safeString(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}

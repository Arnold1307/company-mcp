package de.papplic.ccr.portal.dto;

import de.papplic.ccr.audit.AuditEvent;

import java.time.Instant;
import java.util.Map;
import java.util.UUID;

public record AuditEventResponse(UUID id, UUID actorId, String action, String targetType,
                                 UUID targetId, Map<String, Object> details, Instant occurredAt) {
    public static AuditEventResponse from(AuditEvent event) {
        return new AuditEventResponse(event.getId(), event.getActorId(), event.getAction(),
                event.getTargetType(), event.getTargetId(), event.getDetails(), event.getOccurredAt());
    }
}

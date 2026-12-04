package de.papplic.ccr.evidence;

import java.util.Map;
import java.util.UUID;

/**
 * Domänenereignis nach erfolgreichem Commit eines neu akzeptierten {@code incident.closed}-Ereignisses (WS-10).
 */
public record IncidentClosedStoredEvent(
        UUID tenantId,
        UUID eventId,
        String traceId,
        String explicitSpecRef,
        Map<String, Object> payload) {
}

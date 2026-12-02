package de.papplic.ccr.evidence;

import java.util.UUID;

/**
 * Internes Domänenereignis nach dem Commit eines akzeptierten {@code model.changed}- oder
 * {@code skill.publish_requested}-Ereignisses im Ereignisspeicher (WS-11).
 */
public record RegressionTriggerStoredEvent(UUID tenantId, UUID eventId, String eventType, String targetRef) {}

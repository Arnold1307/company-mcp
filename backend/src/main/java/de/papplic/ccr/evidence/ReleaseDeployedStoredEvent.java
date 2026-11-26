package de.papplic.ccr.evidence;

import java.util.UUID;

/**
 * Internes Domänenereignis nach dem Commit eines neu akzeptierten {@code release.deployed}-Ereignisses
 * im Ereignisspeicher (WS-06 A-3). Duplikate und abgelehnte Ereignisse lösen dieses Ereignis nicht aus.
 */
public record ReleaseDeployedStoredEvent(UUID tenantId, String releaseId, UUID eventId) {}

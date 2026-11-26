package de.papplic.ccr.evidence;

import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class EvidenceAutoBuildListenerTest {

    @Test
    void triggersBuildWhenEnabled() {
        EvidenceService service = mock(EvidenceService.class);
        UUID tenantId = UUID.randomUUID();
        UUID eventId = UUID.randomUUID();
        when(service.build(tenantId, "REL-1", EvidenceAutoBuildListener.AUTO_BUILT_BY))
                .thenReturn(new EvidenceService.StoredRevision(1, "sha256:abc", "{}"));

        var listener = new EvidenceAutoBuildListener(service, true);
        listener.onReleaseDeployed(new ReleaseDeployedStoredEvent(tenantId, "REL-1", eventId));

        verify(service).build(tenantId, "REL-1", EvidenceAutoBuildListener.AUTO_BUILT_BY);
    }

    @Test
    void doesNothingWhenDisabled() {
        EvidenceService service = mock(EvidenceService.class);
        var listener = new EvidenceAutoBuildListener(service, false);

        listener.onReleaseDeployed(new ReleaseDeployedStoredEvent(UUID.randomUUID(), "REL-1", UUID.randomUUID()));

        verifyNoInteractions(service);
    }

    @Test
    void swallowsInvalidPayloadOrConflictWithoutBreakingIngestion() {
        EvidenceService service = mock(EvidenceService.class);
        UUID tenantId = UUID.randomUUID();
        when(service.build(tenantId, "REL-BAD", EvidenceAutoBuildListener.AUTO_BUILT_BY))
                .thenThrow(new IllegalArgumentException("release.commitFrom fehlt"));
        when(service.build(tenantId, "REL-CONFLICT", EvidenceAutoBuildListener.AUTO_BUILT_BY))
                .thenThrow(new EvidenceService.ConflictException("parallel build"));

        var listener = new EvidenceAutoBuildListener(service, true);
        listener.onReleaseDeployed(new ReleaseDeployedStoredEvent(tenantId, "REL-BAD", UUID.randomUUID()));
        listener.onReleaseDeployed(new ReleaseDeployedStoredEvent(tenantId, "REL-CONFLICT", UUID.randomUUID()));

        verify(service).build(tenantId, "REL-BAD", EvidenceAutoBuildListener.AUTO_BUILT_BY);
        verify(service).build(tenantId, "REL-CONFLICT", EvidenceAutoBuildListener.AUTO_BUILT_BY);
    }
}

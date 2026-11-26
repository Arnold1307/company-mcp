package de.papplic.ccr.evidence;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Baut bei Eingang eines {@code release.deployed}-Ereignisses automatisch eine neue Nachweis-Revision
 * (WS-06 A-3). Fehler beim Bau (z. B. fehlende Release-Pflichtfelder oder paralleler Bau-Konflikt)
 * werden protokolliert und verhindern nie das Speichern des ursprünglichen Ereignisses.
 */
@Slf4j
@Component
public class EvidenceAutoBuildListener {

    public static final String AUTO_BUILT_BY = "system:release.deployed";

    private final EvidenceService evidenceService;
    private final boolean enabled;

    public EvidenceAutoBuildListener(
            EvidenceService evidenceService,
            @Value("${company-mcp.evidence.auto-build-on-deploy:true}") boolean enabled) {
        this.evidenceService = evidenceService;
        this.enabled = enabled;
    }

    @EventListener
    public void onReleaseDeployed(ReleaseDeployedStoredEvent event) {
        if (!enabled) {
            return;
        }
        try {
            EvidenceService.StoredRevision built =
                    evidenceService.build(event.tenantId(), event.releaseId(), AUTO_BUILT_BY);
            log.info("Automatischer Nachweis gebaut: releaseId={}, revision={}, eventId={}",
                    event.releaseId(), built.revision(), event.eventId());
        } catch (IllegalArgumentException | EvidenceService.NotFoundException | EvidenceService.ConflictException e) {
            log.warn("Automatischer Nachweis-Bau für releaseId={} (eventId={}) übersprungen: {}",
                    event.releaseId(), event.eventId(), e.getMessage());
        } catch (RuntimeException e) {
            log.warn("Automatischer Nachweis-Bau für releaseId={} (eventId={}) fehlgeschlagen ({})",
                    event.releaseId(), event.eventId(), e.getClass().getSimpleName(), e);
        }
    }
}

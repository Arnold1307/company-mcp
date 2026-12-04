package de.papplic.ccr.incidents;

import de.papplic.ccr.evidence.IncidentClosedStoredEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Reagiert auf neu akzeptierte {@code incident.closed}-Ereignisse und löst den WS-10-Rückkanal aus.
 * Fehler werden protokolliert, damit die Event-Annahme in {@code EventStoreService} nicht scheitert.
 */
@Slf4j
@Component
public class IncidentClosedListener {

    private final IncidentFeedbackService feedbackService;
    private final boolean enabled;

    public IncidentClosedListener(
            IncidentFeedbackService feedbackService,
            @Value("${company-mcp.incidents.feedback-enabled:true}") boolean enabled) {
        this.feedbackService = feedbackService;
        this.enabled = enabled;
    }

    @EventListener
    public void onIncidentClosed(IncidentClosedStoredEvent event) {
        if (!enabled || event == null) {
            return;
        }
        try {
            feedbackService.processClosedIncident(event);
        } catch (RuntimeException e) {
            log.warn("WS-10 Rückkanal für incident.closed ({}) fehlgeschlagen: {}",
                    event.eventId(), e.getMessage());
        }
    }
}

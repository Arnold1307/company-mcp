package de.papplic.ccr.eval;

import de.papplic.ccr.evidence.RegressionTriggerStoredEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Reagiert nach dem Commit auf akzeptierte {@code model.changed}- und {@code skill.publish_requested}-Ereignisse
 * und speichert einen zugehörigen WS-11-Regressionslauf.
 */
@Slf4j
@Component
public class RegressionTriggerListener {

    private final RegressionRunService regressionRunService;
    private final boolean enabled;

    public RegressionTriggerListener(
            RegressionRunService regressionRunService,
            @Value("${company-mcp.regression.auto-run-on-events:true}") boolean enabled) {
        this.regressionRunService = regressionRunService;
        this.enabled = enabled;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRegressionTrigger(RegressionTriggerStoredEvent event) {
        if (!enabled || event == null) {
            return;
        }
        try {
            var run = regressionRunService.recordAutoTrigger(
                    event.tenantId(), event.eventId(), event.eventType(), event.targetRef());
            log.info("WS-11 Regressionslauf protokolliert: id={}, type={}, target={}, status={}",
                    run.id(), run.triggerEventType(), run.targetRef(), run.status());
        } catch (RuntimeException e) {
            log.warn("WS-11 Regressionslauf für {} ({}) fehlgeschlagen: {}",
                    event.eventType(), event.eventId(), e.getMessage());
        }
    }
}

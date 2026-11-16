package de.papplic.ccr.governance;

import de.papplic.ccr.common.events.GovernanceEvents.AuditableEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Component
@RequiredArgsConstructor
@Slf4j
public class GovernanceAuditEventListener {

    private final GovernanceAuditService auditService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onAuditableEvent(AuditableEvent event) {
        try {
            auditService.record(event.auditEntry());
        } catch (Exception e) {
            log.warn("Failed to persist governance audit event {}: {}", event.getClass().getSimpleName(), e.getMessage());
        }
    }
}

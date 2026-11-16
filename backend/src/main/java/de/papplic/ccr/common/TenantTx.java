package de.papplic.ccr.common;

import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.iam.TprPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;
import java.util.function.Supplier;

/**
 * Executes database work inside a transaction with PostgreSQL RLS tenant context active.
 * Required for all FORCE ROW LEVEL SECURITY tables introduced across V24+.
 */
@Component
@RequiredArgsConstructor
public class TenantTx {

    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;

    public <T> T run(UUID tenantId, Supplier<T> work) {
        return transactionTemplate.execute(status -> {
            tenantContext.activate(tenantId);
            return work.get();
        });
    }

    public <T> T run(TprPrincipal principal, Supplier<T> work) {
        return run(principal.tenantId(), work);
    }

    public void runVoid(UUID tenantId, Runnable work) {
        transactionTemplate.executeWithoutResult(status -> {
            tenantContext.activate(tenantId);
            work.run();
        });
    }

    public void runVoid(TprPrincipal principal, Runnable work) {
        runVoid(principal.tenantId(), work);
    }

    public <T> T runNew(UUID tenantId, Supplier<T> work) {
        TransactionTemplate requiresNew = new TransactionTemplate(transactionTemplate.getTransactionManager());
        requiresNew.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return requiresNew.execute(status -> {
            tenantContext.activate(tenantId);
            return work.get();
        });
    }
}

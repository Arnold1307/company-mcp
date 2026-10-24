package de.papplic.ccr.telemetry;

import de.papplic.ccr.iam.TenantContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class TelemetryService {

    private final TprUsageRepository usageRepo;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;

    /**
     * Fire-and-forget usage recording. Runs on its own virtual thread so the calling
     * MCP tool invocation never blocks on telemetry persistence. A failed write is logged
     * with its context; it never reaches the caller.
     */
    public void recordAsync(UUID tenantId, UUID userId, UUID itemId, UUID versionId,
                            UUID projectId, UsageAction action) {
        Thread.startVirtualThread(() -> {
            try {
                transactionTemplate.execute(status -> {
                    tenantContext.activate(tenantId);
                    TprUsage usage = new TprUsage();
                    usage.setTenantId(tenantId);
                    usage.setUserId(userId);
                    usage.setItemId(itemId);
                    usage.setVersionId(versionId);
                    usage.setProjectId(projectId);
                    usage.setAction(action);
                    return usageRepo.save(usage);
                });
            } catch (RuntimeException e) {
                log.warn("Failed to record usage event {} for item {} (tenant {}): {}",
                        action, itemId, tenantId, e.toString());
            }
        });
    }
}

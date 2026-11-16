package de.papplic.ccr.governance;

import de.papplic.ccr.iam.TenantRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
@RequiredArgsConstructor
@Slf4j
public class MrStatusPoller {

    private final TenantRepository tenantRepository;
    private final SubmissionService submissionService;

    @Scheduled(fixedDelayString = "${kanon.gitlab.poll-interval-ms:60000}", initialDelayString = "30000")
    public void pollAllTenants() {
        try {
            tenantRepository.findAll().forEach(tenant -> {
                try {
                    submissionService.pollOpenMergeRequestsForTenant(tenant.getId());
                } catch (Exception ex) {
                    log.debug("MR poll skipped for tenant {}: {}", tenant.getId(), ex.getMessage());
                }
            });
        } catch (Exception ex) {
            log.debug("MR poll skipped: {}", ex.getMessage());
        }
    }
}

package de.papplic.ccr.portal;

import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.iam.TenantRepository;
import de.papplic.ccr.iam.TprPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.util.Map;

@RestController
@RequestMapping("/api/v1/tenants")
@RequiredArgsConstructor
public class TenantController {

    private final TenantRepository tenantRepo;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final Scheduler virtualScheduler;

    @GetMapping("/{slug}")
    public Mono<Map<String, Object>> getTenant(@PathVariable String slug,
                                                @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> transactionTemplate.execute(status -> {
            tenantContext.activate(principal.tenantId());
            var tenant = tenantRepo.findBySlug(slug).orElseThrow();
            return Map.<String, Object>of(
                    "id", tenant.getId().toString(),
                    "slug", tenant.getSlug(),
                    "name", tenant.getName());
        })).subscribeOn(virtualScheduler);
    }
}

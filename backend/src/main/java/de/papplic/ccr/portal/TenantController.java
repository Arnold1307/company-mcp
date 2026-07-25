package de.papplic.ccr.portal;

import de.papplic.ccr.iam.*;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/api/v1/tenants")
@RequiredArgsConstructor
public class TenantController {

    private final TenantRepository tenantRepo;
    private final ProjectRepository projectRepo;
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

    @GetMapping("/{slug}/projects")
    public Mono<List<Map<String, Object>>> listProjects(@PathVariable String slug,
                                                         @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> transactionTemplate.execute(status -> {
            tenantContext.activate(principal.tenantId());
            return projectRepo.findByTenantId(principal.tenantId()).stream()
                    .map(p -> Map.<String, Object>of(
                            "id", p.getId().toString(),
                            "slug", p.getSlug(),
                            "name", p.getName()))
                    .toList();
        })).subscribeOn(virtualScheduler);
    }

    @GetMapping("/{tenantSlug}/projects/{projectSlug}")
    public Mono<Map<String, Object>> getProject(@PathVariable String tenantSlug,
                                                 @PathVariable String projectSlug,
                                                 @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> transactionTemplate.execute(status -> {
            tenantContext.activate(principal.tenantId());
            var project = projectRepo.findByTenantIdAndSlug(principal.tenantId(), projectSlug).orElseThrow();
            return Map.<String, Object>of(
                    "id", project.getId().toString(),
                    "slug", project.getSlug(),
                    "name", project.getName());
        })).subscribeOn(virtualScheduler);
    }
}

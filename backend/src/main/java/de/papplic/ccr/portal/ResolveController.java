package de.papplic.ccr.portal;

import de.papplic.ccr.iam.ProjectRepository;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.resolution.ResolvedItem;
import de.papplic.ccr.resolution.TprResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Tag(name = "Resolve")
@RestController
@RequestMapping("/api/v1/resolve")
@RequiredArgsConstructor
public class ResolveController {

    private final TprResolver resolver;
    private final ProjectRepository projectRepo;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final Scheduler virtualScheduler;

    @Operation(summary = "Resolve effective item set for the authenticated user, optionally simulating a draft version publish", responses = @ApiResponse(responseCode = "200"))
    @GetMapping
    public Mono<List<Map<String, Object>>> resolve(
            @RequestParam(required = false) String projectSlug,
            @RequestParam(required = false) UUID simulateVersionId,
            @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> {
            UUID projectId = null;
            if (projectSlug != null) {
                projectId = transactionTemplate.execute(status -> {
                    tenantContext.activate(p.tenantId());
                    return projectRepo.findByTenantIdAndSlug(p.tenantId(), projectSlug)
                            .orElseThrow().getId();
                });
            }
            List<ResolvedItem> resolved = resolver.resolve(p.tenantId(), p.userId(), projectId, simulateVersionId);
            return resolved.stream()
                    .map(r -> Map.<String, Object>of(
                            "itemId", r.itemId().toString(),
                            "name", r.name(),
                            "displayName", r.displayName(),
                            "description", r.description() != null ? r.description() : "",
                            "type", r.type().name(),
                            "scopeType", r.scopeType().name(),
                            "versionNumber", r.versionNumber(),
                            "contentType", r.contentType(),
                            "versionId", r.versionId().toString()))
                    .toList();
        }).subscribeOn(virtualScheduler);
    }
}
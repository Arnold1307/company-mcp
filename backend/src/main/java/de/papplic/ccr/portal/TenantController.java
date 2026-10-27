package de.papplic.ccr.portal;

import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.iam.*;
import de.papplic.ccr.portal.dto.CreateProjectRequest;
import de.papplic.ccr.portal.dto.ProjectResponse;
import de.papplic.ccr.portal.dto.UpdateProjectRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;

@Tag(name = "Tenants & Projects")
@RestController
@RequestMapping("/api/v1/tenants")
@RequiredArgsConstructor
public class TenantController {

    private final TenantRepository tenantRepo;
    private final ProjectRepository projectRepo;
    private final ProjectService projectService;
    private final RBACAuthorizer rbacAuthorizer;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final Scheduler virtualScheduler;

    @Operation(summary = "Get tenant by slug", responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/{slug}")
    public Mono<Map<String, Object>> getTenant(@PathVariable String slug,
                                                @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> transactionTemplate.execute(status -> {
            tenantContext.activate(principal.tenantId());
            var tenant = requireCallerTenant(slug, principal);
            return Map.<String, Object>of(
                    "id", tenant.getId().toString(),
                    "slug", tenant.getSlug(),
                    "name", tenant.getName());
        })).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "List projects for a tenant", responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/{slug}/projects")
    public Mono<List<ProjectResponse>> listProjects(@PathVariable String slug,
                                                     @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> transactionTemplate.execute(status -> {
            tenantContext.activate(principal.tenantId());
            requireCallerTenant(slug, principal);
            return projectRepo.findByTenantId(principal.tenantId()).stream()
                    .map(ProjectResponse::from)
                    .toList();
        })).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Get project by slug", responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/{tenantSlug}/projects/{projectSlug}")
    public Mono<ProjectResponse> getProject(@PathVariable String tenantSlug,
                                            @PathVariable String projectSlug,
                                            @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> transactionTemplate.execute(status -> {
            tenantContext.activate(principal.tenantId());
            requireCallerTenant(tenantSlug, principal);
            var project = projectRepo.findByTenantIdAndSlug(principal.tenantId(), projectSlug).orElseThrow();
            return ProjectResponse.from(project);
        })).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Create project for a tenant", responses = @ApiResponse(responseCode = "201"))
    @PostMapping("/{slug}/projects")
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<ProjectResponse> createProject(@PathVariable String slug,
                                               @Valid @RequestBody CreateProjectRequest request,
                                               @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> transactionTemplate.execute(status -> {
            tenantContext.activate(principal.tenantId());
            requireCallerTenant(slug, principal);
            rbacAuthorizer.requireAdmin(principal.tenantId(), principal);
            var project = projectService.create(principal.tenantId(), request.slug(), request.name());
            return ProjectResponse.from(project);
        })).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Rename project", responses = @ApiResponse(responseCode = "200"))
    @PutMapping("/{tenantSlug}/projects/{projectSlug}")
    public Mono<ProjectResponse> renameProject(@PathVariable String tenantSlug,
                                               @PathVariable String projectSlug,
                                               @Valid @RequestBody UpdateProjectRequest request,
                                               @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> transactionTemplate.execute(status -> {
            tenantContext.activate(principal.tenantId());
            requireCallerTenant(tenantSlug, principal);
            rbacAuthorizer.requireAdmin(principal.tenantId(), principal);
            var project = projectService.rename(principal.tenantId(), projectSlug, request.name());
            return ProjectResponse.from(project);
        })).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Delete project", responses = @ApiResponse(responseCode = "204"))
    @DeleteMapping("/{tenantSlug}/projects/{projectSlug}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> deleteProject(@PathVariable String tenantSlug,
                                    @PathVariable String projectSlug,
                                    @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromRunnable(() -> transactionTemplate.executeWithoutResult(status -> {
            tenantContext.activate(principal.tenantId());
            requireCallerTenant(tenantSlug, principal);
            rbacAuthorizer.requireAdmin(principal.tenantId(), principal);
            projectService.delete(principal.tenantId(), projectSlug);
        })).subscribeOn(virtualScheduler).then();
    }

    /**
     * Ensures the requested tenant slug resolves to the caller's own tenant,
     * preventing cross-tenant slug enumeration (the {@code tenant} table itself
     * has no Row-Level Security policy).
     */
    private Tenant requireCallerTenant(String slug, TprPrincipal principal) {
        return tenantRepo.findBySlug(slug)
                .filter(t -> t.getId().equals(principal.tenantId()))
                .orElseThrow(() -> new NoSuchElementException("Tenant not found: " + slug));
    }
}

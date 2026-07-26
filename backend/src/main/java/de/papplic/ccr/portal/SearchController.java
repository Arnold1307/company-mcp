package de.papplic.ccr.portal;

import de.papplic.ccr.iam.ProjectRepository;
import de.papplic.ccr.iam.TenantContext;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.search.SearchResult;
import de.papplic.ccr.search.SemanticSearchService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.util.List;
import java.util.UUID;

/**
 * Hybrid (vector + full-text) search over the caller's tenant.
 *
 * <p>{@code GET /api/v1/search?q=...&projectSlug=...&limit=...} -- authentication
 * is enforced by {@code SecurityConfig} for all {@code /api/**} routes, and the
 * tenant is always taken from the authenticated principal, never from a request
 * parameter.
 */
@Tag(name = "Search")
@RestController
@RequestMapping("/api/v1/search")
@RequiredArgsConstructor
public class SearchController {

    private final SemanticSearchService searchService;
    private final ProjectRepository projectRepo;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final Scheduler virtualScheduler;

    @Operation(summary = "Hybrid search over items", responses = @ApiResponse(responseCode = "200"))
    @GetMapping
    public Mono<List<SearchResult>> search(
            @RequestParam(name = "q", required = false) String query,
            @RequestParam(required = false) String projectSlug,
            @RequestParam(defaultValue = "10") int limit,
            @AuthenticationPrincipal TprPrincipal p) {

        return Mono.fromCallable(() -> {
            if (query == null || query.isBlank()) {
                return List.<SearchResult>of();
            }
            UUID projectId = null;
            if (projectSlug != null && !projectSlug.isBlank()) {
                projectId = transactionTemplate.execute(status -> {
                    tenantContext.activate(p.tenantId());
                    return projectRepo.findByTenantIdAndSlug(p.tenantId(), projectSlug)
                            .map(project -> project.getId())
                            .orElse(null);
                });
            }
            return searchService.search(query, p.tenantId(), projectId, limit);
        }).subscribeOn(virtualScheduler);
    }
}

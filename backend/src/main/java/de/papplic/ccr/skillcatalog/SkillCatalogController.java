package de.papplic.ccr.skillcatalog;

import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.iam.Role;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.skillcatalog.SkillCatalogModels.*;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

@RestController
@RequiredArgsConstructor
public class SkillCatalogController {

    private final SkillCatalogService catalogService;
    private final SkillVersionService versionService;
    private final SkillSearchService searchService;
    private final SkillFileService fileService;
    private final SkillSocialService socialService;
    private final AiDraftService aiDraftService;
    private final SemanticEmbeddingIndexer embeddingIndexer;
    private final RBACAuthorizer rbac;

    // -------------------------------------------------------------------------
    // Search, Facets, Trends, AI Draft & Direct Creation
    // -------------------------------------------------------------------------

    @GetMapping("/api/v1/skills")
    public SkillPageDto list(
            @AuthenticationPrincipal TprPrincipal principal,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) String category,
            @RequestParam(required = false) List<String> roles,
            @RequestParam(required = false) List<String> levels,
            @RequestParam(required = false) Double minRating,
            @RequestParam(required = false) String platform,
            @RequestParam(required = false) Boolean verified,
            @RequestParam(required = false) String sort,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "24") int size
    ) {
        return searchService.search(principal,
                new SearchCriteria(q, category, roles, levels, minRating, platform, verified, sort, page, size));
    }

    @GetMapping("/api/v1/skills/facets")
    public FacetsDto facets(
            @AuthenticationPrincipal TprPrincipal principal,
            @RequestParam(required = false) String q,
            @RequestParam(required = false) List<String> roles,
            @RequestParam(required = false) List<String> levels,
            @RequestParam(required = false) Double minRating,
            @RequestParam(required = false) String platform,
            @RequestParam(required = false) Boolean verified
    ) {
        return searchService.facets(principal,
                new SearchCriteria(q, null, roles, levels, minRating, platform, verified, null, 0, 100));
    }

    @GetMapping("/api/v1/skills/trends")
    public List<TrendDto> trends(@AuthenticationPrincipal TprPrincipal principal) {
        return searchService.trends(principal);
    }

    @PostMapping("/api/v1/skills/ai-draft")
    public SkillDraftResponse generateDraft(
            @AuthenticationPrincipal TprPrincipal principal,
            @Valid @RequestBody SkillDraftRequest request
    ) {
        return aiDraftService.generateDraft(principal.tenantId(), request);
    }

    @PostMapping("/api/v1/skills")
    @ResponseStatus(HttpStatus.CREATED)
    public SkillDetailDto createSkill(
            @AuthenticationPrincipal TprPrincipal principal,
            @Valid @RequestBody CreateSkillRequest request
    ) {
        rbac.requireAnyRole(principal, Role.EDITOR, Role.CURATOR, Role.ADMIN, Role.PLATFORM_ADMIN);
        return versionService.createDirectSkill(principal, request);
    }

    // -------------------------------------------------------------------------
    // Skill Detail, Versions, Files, Diff, Usage, Export
    // -------------------------------------------------------------------------

    @GetMapping("/api/v1/skills/{name}")
    public SkillDetailDto detail(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String name,
            @RequestParam(required = false) String scope,
            @RequestParam(required = false) String version
    ) {
        return catalogService.detail(principal, name, scope, version);
    }

    @GetMapping("/api/v1/skills/{name}/versions/{version}/files")
    public List<FileDto> files(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String name,
            @PathVariable String version,
            @RequestParam(required = false) String scope
    ) {
        return fileService.listFiles(principal, name, scope, version);
    }

    @GetMapping("/api/v1/skills/{name}/versions/{version}/file")
    public FileContentDto fileContent(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String name,
            @PathVariable String version,
            @RequestParam String path,
            @RequestParam(required = false) String scope
    ) {
        return fileService.getFileContent(principal, name, scope, version, path);
    }

    @GetMapping("/api/v1/skills/{name}/diff")
    public DiffDto diff(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String name,
            @RequestParam String from,
            @RequestParam String to,
            @RequestParam(required = false) String scope
    ) {
        return fileService.diff(principal, name, scope, from, to);
    }

    @GetMapping("/api/v1/skills/{name}/usage")
    public UsageSeriesDto usage(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String name,
            @RequestParam(defaultValue = "8") int weeks,
            @RequestParam(required = false) String scope
    ) {
        return catalogService.usage(principal, name, scope, weeks);
    }

    @GetMapping("/api/v1/skills/{name}/export-zip")
    public ResponseEntity<byte[]> exportZip(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String name,
            @RequestParam(required = false) String scope,
            @RequestParam(required = false) String version
    ) {
        byte[] zip = fileService.exportSkillZip(principal, name, scope, version);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + name + "-bundle.zip\"")
                .contentType(MediaType.APPLICATION_OCTET_STREAM)
                .body(zip);
    }

    // -------------------------------------------------------------------------
    // Social: Watch, Like, Comments, Ratings, Issue Reporting
    // -------------------------------------------------------------------------

    @PutMapping("/api/v1/skills/{name}/watch")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void watch(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String name,
            @RequestParam(required = false) String scope
    ) {
        socialService.setWatch(principal, name, scope, true);
    }

    @DeleteMapping("/api/v1/skills/{name}/watch")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void unwatch(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String name,
            @RequestParam(required = false) String scope
    ) {
        socialService.setWatch(principal, name, scope, false);
    }

    @PostMapping("/api/v1/skills/{name}/like")
    public Map<String, Object> toggleLike(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String name,
            @RequestParam(required = false) String scope
    ) {
        return socialService.toggleLike(principal, name, scope);
    }

    @GetMapping("/api/v1/skills/{name}/comments")
    public List<CommentDto> listComments(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String name,
            @RequestParam(required = false) String scope
    ) {
        return socialService.listComments(principal, name, scope);
    }

    @PostMapping("/api/v1/skills/{name}/comments")
    @ResponseStatus(HttpStatus.CREATED)
    public CommentDto addComment(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String name,
            @RequestParam(required = false) String scope,
            @Valid @RequestBody CreateCommentRequest request
    ) {
        return socialService.addComment(principal, name, scope, request);
    }

    @GetMapping("/api/v1/skills/{name}/ratings")
    public RatingPageDto listRatings(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String name,
            @RequestParam(required = false) String scope,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return socialService.listRatings(principal, name, scope, Math.max(0, page), Math.min(Math.max(1, size), 100));
    }

    @GetMapping("/api/v1/skills/{name}/ratings/summary")
    public RatingSummaryDto ratingSummary(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String name,
            @RequestParam(required = false) String scope
    ) {
        return socialService.ratingSummary(principal, name, scope);
    }

    @PutMapping("/api/v1/skills/{name}/ratings/mine")
    public RatingDto rate(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String name,
            @RequestParam(required = false) String scope,
            @Valid @RequestBody RateRequest request
    ) {
        return socialService.rate(principal, name, scope, request);
    }

    @DeleteMapping("/api/v1/skills/{name}/ratings/mine")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void deleteRating(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String name,
            @RequestParam(required = false) String scope
    ) {
        socialService.deleteRating(principal, name, scope);
    }

    @PostMapping("/api/v1/skills/{name}/issues")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void reportIssue(
            @AuthenticationPrincipal TprPrincipal principal,
            @PathVariable String name,
            @RequestParam(required = false) String scope,
            @Valid @RequestBody IssueRequest request
    ) {
        socialService.reportIssue(principal, name, scope, request.text());
    }

    // -------------------------------------------------------------------------
    // Admin Search Index Management
    // -------------------------------------------------------------------------

    @GetMapping("/api/v1/admin/search/status")
    public SearchIndexStatusDto searchStatus(@AuthenticationPrincipal TprPrincipal principal) {
        rbac.requirePlatformAdmin(principal);
        return embeddingIndexer.status(principal.tenantId());
    }

    @PostMapping("/api/v1/admin/search/reindex")
    @ResponseStatus(HttpStatus.ACCEPTED)
    public void reindex(@AuthenticationPrincipal TprPrincipal principal) {
        rbac.requirePlatformAdmin(principal);
        var tenantId = principal.tenantId();
        CompletableFuture.runAsync(() -> embeddingIndexer.reindexAll(tenantId));
    }
}

package de.papplic.ccr.portal;

import de.papplic.ccr.catalog.*;
import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.iam.*;
import de.papplic.ccr.iam.exception.ForbiddenException;
import de.papplic.ccr.portal.dto.CreateItemRequest;
import de.papplic.ccr.portal.dto.BundleImportResult;
import de.papplic.ccr.portal.dto.ItemBundle;
import de.papplic.ccr.portal.dto.UpdateItemRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.util.*;

@Tag(name = "Items")
@RestController
@RequestMapping("/api/v1/items")
@RequiredArgsConstructor
public class ItemController {

    private final ItemService itemService;
    private final Scheduler virtualScheduler;
    private final RBACAuthorizer rbacAuthorizer;
    private final ProjectRepository projectRepository;
    private final TenantContext tenantContext;
    private final TransactionTemplate transactionTemplate;
    private final BundleService bundleService;

    @Operation(summary = "List all items", responses = @ApiResponse(responseCode = "200"))
    @GetMapping
    public Mono<ResponseEntity<List<Map<String, Object>>>> list(
            @AuthenticationPrincipal TprPrincipal p,
            @RequestParam(required = false) String type,
            @RequestParam(required = false) String scope,
            @RequestParam(required = false) String projectSlug,
            @RequestParam(required = false) Integer page,
            @RequestParam(required = false) Integer size) {
        return Mono.fromCallable(() -> {
            ItemType itemType = null;
            if (type != null && !type.isBlank()) {
                try {
                    itemType = ItemType.valueOf(type);
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException(
                            "Invalid type value: " + type + ". Valid values: TOOL, PROMPT, RESOURCE");
                }
            }

            ScopeType scopeType = null;
            if (scope != null && !scope.isBlank()) {
                try {
                    scopeType = ScopeType.valueOf(scope);
                } catch (IllegalArgumentException e) {
                    throw new IllegalArgumentException(
                            "Invalid scope value: " + scope + ". Valid values: TENANT, PROJECT, USER");
                }
            }

            UUID scopeId = null;
            if (projectSlug != null && !projectSlug.isBlank()) {
                scopeId = transactionTemplate.execute(status -> {
                    tenantContext.activate(p.tenantId());
                    return projectRepository.findByTenantIdAndSlug(p.tenantId(), projectSlug)
                            .map(Project::getId)
                            .orElseThrow(() -> new NoSuchElementException("Project not found: " + projectSlug));
                });
            }

            // Pagination support (T-7)
            if (page != null || size != null) {
                int pageNum = page != null ? page : 0;
                int pageSize = size != null ? size : 20;

                if (pageNum < 0) {
                    throw new IllegalArgumentException("page must be non-negative");
                }
                if (pageSize < 1 || pageSize > 100) {
                    throw new IllegalArgumentException("size must be between 1 and 100");
                }

                Page<TprItem> pageResult = itemService.findPageByFilters(
                        p.tenantId(), itemType, scopeType, scopeId,
                        PageRequest.of(pageNum, pageSize, Sort.by("name").ascending()));

                HttpHeaders headers = new HttpHeaders();
                headers.add("X-Total-Count", String.valueOf(pageResult.getTotalElements()));
                headers.add("X-Page-Number", String.valueOf(pageResult.getNumber()));
                headers.add("X-Page-Size", String.valueOf(pageResult.getSize()));
                headers.add("X-Total-Pages", String.valueOf(pageResult.getTotalPages()));

                List<Map<String, Object>> content = pageResult.getContent().stream()
                        .map(this::toMap)
                        .toList();

                return ResponseEntity.ok().headers(headers).body(content);
            }

            List<TprItem> items = itemService.findByFilters(p.tenantId(), itemType, scopeType, scopeId);
            return ResponseEntity.ok(items.stream().map(this::toMap).toList());
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Get item by ID", responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/{itemId}")
    public Mono<Map<String, Object>> get(@PathVariable UUID itemId,
                                          @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> toMap(itemService.findById(p.tenantId(), itemId)))
                .subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Export an item and its versions as a portable bundle")
    @GetMapping("/{itemId}/export")
    public Mono<ItemBundle> exportBundle(@PathVariable UUID itemId, @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> bundleService.exportBundle(p.tenantId(), itemId))
                .subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Import an item bundle atomically; use dryRun to validate without writes")
    @PostMapping("/import")
    public Mono<BundleImportResult> importBundle(@RequestParam(defaultValue = "false") boolean dryRun,
                                                  @RequestBody ItemBundle bundle,
                                                  @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> {
            if (bundle == null || bundle.item() == null || bundle.item().scopeType() == null) {
                throw new IllegalArgumentException("Bundle item scope is required");
            }
            ScopeType scopeType = bundle.item().scopeType();
            UUID scopeId = switch (scopeType) {
                case TENANT -> p.tenantId();
                case USER -> p.userId();
                case PROJECT -> bundle.item().scopeId();
            };
            if (scopeType == ScopeType.PROJECT && scopeId == null) {
                throw new IllegalArgumentException("Project bundles must include a project scopeId");
            }
            switch (scopeType) {
                case TENANT -> rbacAuthorizer.requireAdmin(p.tenantId(), p);
                case PROJECT -> rbacAuthorizer.requireEditor(scopeId, p);
                case USER -> { /* imports are always owned by the current user */ }
            }
            ItemBundle normalized = new ItemBundle(bundle.formatVersion(), bundle.exportedAt(),
                    new ItemBundle.ItemData(bundle.item().name(), bundle.item().displayName(), bundle.item().description(),
                            bundle.item().type(), scopeType, scopeId), bundle.versions());
            return bundleService.importBundle(p.tenantId(), p.userId(), normalized, dryRun);
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Create a new item", responses = @ApiResponse(responseCode = "201"))
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<Map<String, Object>> create(@Valid @RequestBody CreateItemRequest request,
                                             @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> {
            ScopeType scopeType = ScopeType.valueOf(request.getScopeType());
            switch (scopeType) {
                case TENANT  -> rbacAuthorizer.requireAdmin(p.tenantId(), p);
                case PROJECT -> rbacAuthorizer.requireEditor(UUID.fromString(request.getScopeId()), p);
                case USER    -> {
                    if (!request.getScopeId().equals(p.userId().toString())) {
                        throw new ForbiddenException("You can only create User-scoped MCPs for yourself");
                    }
                }
            }
            TprItem item = itemService.create(
                    p.tenantId(),
                    request.getName(),
                    request.getDisplayName(),
                    request.getDescription(),
                    ItemType.valueOf(request.getType()),
                    scopeType,
                    UUID.fromString(request.getScopeId()),
                    p.userId());
            return toMap(item);
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Update an item", responses = @ApiResponse(responseCode = "200"))
    @PutMapping("/{itemId}")
    public Mono<Map<String, Object>> update(@PathVariable UUID itemId,
                                             @Valid @RequestBody UpdateItemRequest request,
                                             @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> {
            TprItem item = itemService.findById(p.tenantId(), itemId);
            checkWritePermission(item, p);
            TprItem updated = itemService.update(p.tenantId(), itemId, request.getDisplayName(), request.getDescription(), p.userId());
            return toMap(updated);
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Delete an item", responses = @ApiResponse(responseCode = "204"))
    @DeleteMapping("/{itemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> delete(@PathVariable UUID itemId,
                              @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromRunnable(() -> {
            TprItem item = itemService.findById(p.tenantId(), itemId);
            checkWritePermission(item, p);
            itemService.delete(p.tenantId(), itemId, p.userId());
        }).subscribeOn(virtualScheduler).then();
    }

    private void checkWritePermission(TprItem item, TprPrincipal p) {
        switch (item.getScopeType()) {
            case TENANT  -> rbacAuthorizer.requireAdmin(p.tenantId(), p);
            case PROJECT -> rbacAuthorizer.requireEditor(item.getScopeId(), p);
            case USER    -> {
                if (!item.getScopeId().equals(p.userId())) {
                    throw new ForbiddenException("You do not own this user-scoped MCP");
                }
            }
        }
    }

    private Map<String, Object> toMap(TprItem item) {
        return Map.of(
                "id", item.getId().toString(),
                "name", item.getName(),
                "displayName", item.getDisplayName() != null ? item.getDisplayName() : item.getName(),
                "description", item.getDescription() != null ? item.getDescription() : "",
                "type", item.getType().name(),
                "scopeType", item.getScopeType().name(),
                "scopeId", item.getScopeId().toString(),
                "tenantId", item.getTenantId().toString(),
                "createdAt", item.getCreatedAt().toString(),
                "createdBy", item.getCreatedBy() != null ? item.getCreatedBy().toString() : ""
        );
    }
}

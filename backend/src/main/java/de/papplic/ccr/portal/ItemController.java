package de.papplic.ccr.portal;

import de.papplic.ccr.catalog.*;
import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.iam.*;
import de.papplic.ccr.iam.exception.ForbiddenException;
import de.papplic.ccr.portal.dto.CreateItemRequest;
import de.papplic.ccr.portal.dto.UpdateItemRequest;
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

    @Operation(summary = "List all items", responses = @ApiResponse(responseCode = "200"))
    @GetMapping
    public Mono<List<Map<String, Object>>> list(@AuthenticationPrincipal TprPrincipal p,
                                                 @RequestParam(required = false) String type,
                                                 @RequestParam(required = false) String scope,
                                                 @RequestParam(required = false) String projectSlug) {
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

            List<TprItem> items = itemService.findByFilters(p.tenantId(), itemType, scopeType, scopeId);
            return items.stream().map(this::toMap).toList();
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Get item by ID", responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/{itemId}")
    public Mono<Map<String, Object>> get(@PathVariable UUID itemId,
                                          @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> toMap(itemService.findById(p.tenantId(), itemId)))
                .subscribeOn(virtualScheduler);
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
            TprItem updated = itemService.update(p.tenantId(), itemId,
                    request.getDisplayName(), request.getDescription());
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
            itemService.delete(p.tenantId(), itemId);
        }).subscribeOn(virtualScheduler).then();
    }

    private void checkWritePermission(TprItem item, TprPrincipal p) {
        switch (item.getScopeType()) {
            case TENANT  -> rbacAuthorizer.requireAdmin(p.tenantId(), p);
            case PROJECT -> rbacAuthorizer.requireEditor(item.getScopeId(), p);
            case USER    -> {
                if (!item.getScopeId().equals(p.userId())) {
                    throw new ForbiddenException("You can only edit your own User-scoped MCPs");
                }
            }
        }
    }

    private Map<String, Object> toMap(TprItem item) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", item.getId().toString());
        map.put("name", item.getName());
        map.put("displayName", item.getDisplayName());
        map.put("description", item.getDescription() != null ? item.getDescription() : "");
        map.put("type", item.getType().name());
        map.put("scopeType", item.getScopeType().name());
        map.put("scopeId", item.getScopeId().toString());
        return map;
    }
}

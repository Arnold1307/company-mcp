package de.papplic.ccr.portal;

import de.papplic.ccr.catalog.*;
import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.iam.ScopeType;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.portal.dto.CreateItemRequest;
import de.papplic.ccr.portal.dto.UpdateItemRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Tag(name = "Items")
@RestController
@RequestMapping("/api/v1/items")
@RequiredArgsConstructor
public class ItemController {

    private final ItemService itemService;
    private final Scheduler virtualScheduler;
    private final RBACAuthorizer rbacAuthorizer;

    @Operation(summary = "List all items", responses = @ApiResponse(responseCode = "200"))
    @GetMapping
    public Mono<List<Map<String, Object>>> list(@AuthenticationPrincipal TprPrincipal p,
                                                 @RequestParam(required = false) String type) {
        return Mono.fromCallable(() -> {
            List<TprItem> items = type != null
                    ? itemService.findByType(p.tenantId(), ItemType.valueOf(type))
                    : itemService.findAll(p.tenantId());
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
            rbacAuthorizer.requireAdmin(p.tenantId(), p);
            TprItem item = itemService.create(
                    p.tenantId(),
                    request.getName(),
                    request.getDisplayName(),
                    request.getDescription(),
                    ItemType.valueOf(request.getType()),
                    ScopeType.valueOf(request.getScopeType()),
                    UUID.fromString(request.getScopeId()),
                    Enforcement.valueOf(request.getEnforcement()),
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
            rbacAuthorizer.requireAdmin(p.tenantId(), p);
            TprItem item = itemService.update(
                    p.tenantId(), itemId,
                    request.getDisplayName(),
                    request.getDescription(),
                    Enforcement.valueOf(request.getEnforcement()));
            return toMap(item);
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Delete an item", responses = @ApiResponse(responseCode = "204"))
    @DeleteMapping("/{itemId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> delete(@PathVariable UUID itemId,
                              @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromRunnable(() -> {
            rbacAuthorizer.requireAdmin(p.tenantId(), p);
            itemService.delete(p.tenantId(), itemId);
        }).subscribeOn(virtualScheduler).then();
    }

    private Map<String, Object> toMap(TprItem item) {
        return Map.of(
                "id", item.getId().toString(),
                "name", item.getName(),
                "displayName", item.getDisplayName(),
                "description", item.getDescription() != null ? item.getDescription() : "",
                "type", item.getType().name(),
                "scopeType", item.getScopeType().name(),
                "enforcement", item.getEnforcement().name());
    }
}

package de.papplic.ccr.portal;

import de.papplic.ccr.catalog.*;
import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.iam.ScopeType;
import de.papplic.ccr.iam.TprPrincipal;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/items")
@RequiredArgsConstructor
public class ItemController {

    private final ItemService itemService;
    private final Scheduler virtualScheduler;
    private final RBACAuthorizer rbacAuthorizer;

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

    @GetMapping("/{itemId}")
    public Mono<Map<String, Object>> get(@PathVariable UUID itemId,
                                          @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> toMap(itemService.findById(p.tenantId(), itemId)))
                .subscribeOn(virtualScheduler);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<Map<String, Object>> create(@RequestBody Map<String, String> body,
                                             @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> {
            rbacAuthorizer.requireAdmin(p.tenantId(), p);
            TprItem item = itemService.create(
                    p.tenantId(),
                    body.get("name"),
                    body.get("displayName"),
                    body.get("description"),
                    ItemType.valueOf(body.get("type")),
                    ScopeType.valueOf(body.get("scopeType")),
                    UUID.fromString(body.get("scopeId")),
                    Enforcement.valueOf(body.get("enforcement")),
                    p.userId());
            return toMap(item);
        }).subscribeOn(virtualScheduler);
    }

    @PutMapping("/{itemId}")
    public Mono<Map<String, Object>> update(@PathVariable UUID itemId,
                                             @RequestBody Map<String, String> body,
                                             @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> {
            rbacAuthorizer.requireAdmin(p.tenantId(), p);
            TprItem item = itemService.update(
                    p.tenantId(), itemId,
                    body.get("displayName"),
                    body.get("description"),
                    Enforcement.valueOf(body.get("enforcement")));
            return toMap(item);
        }).subscribeOn(virtualScheduler);
    }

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

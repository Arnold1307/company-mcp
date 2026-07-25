package de.papplic.ccr.portal;

import de.papplic.ccr.catalog.ContentType;
import de.papplic.ccr.catalog.TprItemVersion;
import de.papplic.ccr.catalog.VersionService;
import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.portal.dto.CreateVersionRequest;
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

@RestController
@RequestMapping("/api/v1/items/{itemId}/versions")
@RequiredArgsConstructor
public class VersionController {

    private final VersionService versionService;
    private final Scheduler virtualScheduler;
    private final RBACAuthorizer rbacAuthorizer;

    @GetMapping
    public Mono<List<Map<String, Object>>> list(@PathVariable UUID itemId,
                                                 @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() ->
                versionService.findByItemId(p.tenantId(), itemId).stream()
                        .map(this::toMap).toList()
        ).subscribeOn(virtualScheduler);
    }

    @GetMapping("/{versionId}")
    public Mono<Map<String, Object>> get(@PathVariable UUID itemId,
                                          @PathVariable UUID versionId,
                                          @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> toMap(versionService.findById(p.tenantId(), versionId)))
                .subscribeOn(virtualScheduler);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<Map<String, Object>> create(@PathVariable UUID itemId,
                                             @Valid @RequestBody CreateVersionRequest request,
                                             @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> toMap(versionService.create(
                p.tenantId(), itemId,
                request.getVersionNumber(),
                ContentType.valueOf(request.getContentType()),
                request.getContent()
        ))).subscribeOn(virtualScheduler);
    }

    @PutMapping("/{versionId}/publish")
    public Mono<Map<String, Object>> publish(@PathVariable UUID itemId,
                                              @PathVariable UUID versionId,
                                              @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> {
            rbacAuthorizer.requireEditor(null, p);
            return toMap(versionService.publish(p.tenantId(), versionId));
        }).subscribeOn(virtualScheduler);
    }

    @PutMapping("/{versionId}/deprecate")
    public Mono<Map<String, Object>> deprecate(@PathVariable UUID itemId,
                                                @PathVariable UUID versionId,
                                                @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> {
            rbacAuthorizer.requireEditor(null, p);
            return toMap(versionService.deprecate(p.tenantId(), versionId));
        }).subscribeOn(virtualScheduler);
    }

    @PutMapping("/{versionId}/archive")
    public Mono<Map<String, Object>> archive(@PathVariable UUID itemId,
                                              @PathVariable UUID versionId,
                                              @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> {
            rbacAuthorizer.requireEditor(null, p);
            return toMap(versionService.archive(p.tenantId(), versionId));
        }).subscribeOn(virtualScheduler);
    }

    private Map<String, Object> toMap(TprItemVersion v) {
        return Map.of(
                "id", v.getId().toString(),
                "versionNumber", v.getVersionNumber(),
                "channel", v.getChannel().name(),
                "lifecycle", v.getLifecycle().name(),
                "contentType", v.getContentType().name(),
                "content", v.getContent());
    }
}

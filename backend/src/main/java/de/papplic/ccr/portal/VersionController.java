package de.papplic.ccr.portal;

import de.papplic.ccr.catalog.ContentType;
import de.papplic.ccr.catalog.ItemService;
import de.papplic.ccr.catalog.TprItem;
import de.papplic.ccr.catalog.TprItemVersion;
import de.papplic.ccr.catalog.VersionService;
import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.iam.exception.ForbiddenException;
import de.papplic.ccr.portal.dto.CreateVersionRequest;
import de.papplic.ccr.portal.dto.UpdateDraftVersionRequest;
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
import java.util.NoSuchElementException;
import java.util.UUID;

@Tag(name = "Versions")
@RestController
@RequestMapping("/api/v1/items/{itemId}/versions")
@RequiredArgsConstructor
public class VersionController {

    private final VersionService versionService;
    private final ItemService itemService;
    private final Scheduler virtualScheduler;
    private final RBACAuthorizer rbacAuthorizer;

    @Operation(summary = "List versions for an item", responses = @ApiResponse(responseCode = "200"))
    @GetMapping
    public Mono<List<Map<String, Object>>> list(@PathVariable UUID itemId,
                                                 @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() ->
                versionService.findByItemId(p.tenantId(), itemId).stream()
                        .map(this::toMap).toList()
        ).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Get a version by ID", responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/{versionId}")
    public Mono<Map<String, Object>> get(@PathVariable UUID itemId,
                                          @PathVariable UUID versionId,
                                          @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> {
            TprItemVersion version = versionService.findById(p.tenantId(), versionId);
            requireVersionBelongsToItem(version, itemId);
            return toMap(version);
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Create a new version", responses = @ApiResponse(responseCode = "201"))
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Mono<Map<String, Object>> create(@PathVariable UUID itemId,
                                             @Valid @RequestBody CreateVersionRequest request,
                                             @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> {
            checkWritePermission(itemService.findById(p.tenantId(), itemId), p);
            return toMap(versionService.create(
                    p.tenantId(), itemId,
                    request.getVersionNumber(),
                    ContentType.valueOf(request.getContentType()),
                    request.getContent(),
                    p.userId()
            ));
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Update a DRAFT version", responses = {
            @ApiResponse(responseCode = "200"), @ApiResponse(responseCode = "404"),
            @ApiResponse(responseCode = "409", description = "Version is not a DRAFT")})
    @PutMapping("/{versionId}")
    public Mono<Map<String, Object>> updateDraft(@PathVariable UUID itemId,
                                                  @PathVariable UUID versionId,
                                                  @Valid @RequestBody UpdateDraftVersionRequest request,
                                                  @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> {
            checkWritePermission(itemService.findById(p.tenantId(), itemId), p);
            requireVersionBelongsToItem(versionService.findById(p.tenantId(), versionId), itemId);
            return toMap(versionService.updateDraft(p.tenantId(), versionId,
                    ContentType.valueOf(request.getContentType()), request.getContent(), p.userId()));
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Delete a DRAFT version", responses = {
            @ApiResponse(responseCode = "204"), @ApiResponse(responseCode = "404"),
            @ApiResponse(responseCode = "409", description = "Version is not a DRAFT")})
    @DeleteMapping("/{versionId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public Mono<Void> deleteDraft(@PathVariable UUID itemId,
                                  @PathVariable UUID versionId,
                                  @AuthenticationPrincipal TprPrincipal p) {
        return Mono.<Void>fromCallable(() -> {
            checkWritePermission(itemService.findById(p.tenantId(), itemId), p);
            requireVersionBelongsToItem(versionService.findById(p.tenantId(), versionId), itemId);
            versionService.deleteDraft(p.tenantId(), versionId, p.userId());
            return null;
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Publish a version (DRAFT → PUBLISHED)", responses = @ApiResponse(responseCode = "200"))
    @PutMapping("/{versionId}/publish")
    public Mono<Map<String, Object>> publish(@PathVariable UUID itemId,
                                              @PathVariable UUID versionId,
                                              @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> {
            checkWritePermission(itemService.findById(p.tenantId(), itemId), p);
            requireVersionBelongsToItem(versionService.findById(p.tenantId(), versionId), itemId);
            return toMap(versionService.publish(p.tenantId(), versionId, p.userId()));
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Republish a DEPRECATED version (rollback)", responses = {
            @ApiResponse(responseCode = "200"), @ApiResponse(responseCode = "404"),
            @ApiResponse(responseCode = "409", description = "Version is not DEPRECATED")})
    @PutMapping("/{versionId}/republish")
    public Mono<Map<String, Object>> republish(@PathVariable UUID itemId,
                                                @PathVariable UUID versionId,
                                                @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> {
            checkWritePermission(itemService.findById(p.tenantId(), itemId), p);
            requireVersionBelongsToItem(versionService.findById(p.tenantId(), versionId), itemId);
            return toMap(versionService.republish(p.tenantId(), versionId, p.userId()));
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Deprecate a version (PUBLISHED → DEPRECATED)", responses = @ApiResponse(responseCode = "200"))
    @PutMapping("/{versionId}/deprecate")
    public Mono<Map<String, Object>> deprecate(@PathVariable UUID itemId,
                                                @PathVariable UUID versionId,
                                                @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> {
            checkWritePermission(itemService.findById(p.tenantId(), itemId), p);
            requireVersionBelongsToItem(versionService.findById(p.tenantId(), versionId), itemId);
            return toMap(versionService.deprecate(p.tenantId(), versionId, p.userId()));
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Archive a version (DEPRECATED → ARCHIVED)", responses = @ApiResponse(responseCode = "200"))
    @PutMapping("/{versionId}/archive")
    public Mono<Map<String, Object>> archive(@PathVariable UUID itemId,
                                              @PathVariable UUID versionId,
                                              @AuthenticationPrincipal TprPrincipal p) {
        return Mono.fromCallable(() -> {
            checkWritePermission(itemService.findById(p.tenantId(), itemId), p);
            requireVersionBelongsToItem(versionService.findById(p.tenantId(), versionId), itemId);
            return toMap(versionService.archive(p.tenantId(), versionId, p.userId()));
        }).subscribeOn(virtualScheduler);
    }

    private void requireVersionBelongsToItem(TprItemVersion version, UUID itemId) {
        if (!version.getItemId().equals(itemId)) {
            throw new NoSuchElementException("Version " + version.getId() + " does not belong to item " + itemId);
        }
    }

    private void checkWritePermission(TprItem item, TprPrincipal p) {
        switch (item.getScopeType()) {
            case TENANT  -> rbacAuthorizer.requireAdmin(p.tenantId(), p);
            case PROJECT -> rbacAuthorizer.requireEditor(item.getScopeId(), p);
            case USER    -> {
                if (!item.getScopeId().equals(p.userId())) {
                    throw new ForbiddenException("You can only manage versions of your own User-scoped MCPs");
                }
            }
        }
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

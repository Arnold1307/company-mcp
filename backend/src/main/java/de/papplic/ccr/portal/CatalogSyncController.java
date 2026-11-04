package de.papplic.ccr.portal;

import de.papplic.ccr.catalog.CatalogSyncService;
import de.papplic.ccr.portal.dto.KanonSyncRequest;
import de.papplic.ccr.portal.dto.KanonSyncResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

@Tag(name = "Catalog Sync")
@RestController
@RequiredArgsConstructor
public class CatalogSyncController {

    private final CatalogSyncService syncService;
    private final Scheduler virtualScheduler;

    @Operation(summary = "Synchronize skill from KANON to TPR catalog", responses = {
            @ApiResponse(responseCode = "200", description = "Skill synchronized successfully")
    })
    @PostMapping(value = {"/api/v1/catalog/sync", "/api/v1/items/sync-from-kanon"})
    public Mono<ResponseEntity<KanonSyncResponse>> syncFromKanon(@Valid @RequestBody KanonSyncRequest request) {
        return Mono.fromCallable(() -> {
            KanonSyncResponse response = syncService.syncFromKanon(request);
            return ResponseEntity.status(HttpStatus.OK).body(response);
        }).subscribeOn(virtualScheduler);
    }
}
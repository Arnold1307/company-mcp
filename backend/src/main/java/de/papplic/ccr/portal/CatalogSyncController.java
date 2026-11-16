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

@Tag(name = "Catalog Sync")
@RestController
@RequiredArgsConstructor
public class CatalogSyncController {

    private final CatalogSyncService syncService;
    private final ServiceTokenGuard serviceTokenGuard;

    @Operation(summary = "Synchronize skill from KANON to TPR catalog", responses = {
            @ApiResponse(responseCode = "200", description = "Skill synchronized successfully"),
            @ApiResponse(responseCode = "401", description = "Service token missing or invalid")
    })
    @PostMapping(value = {"/api/v1/catalog/sync", "/api/v1/items/sync-from-kanon"})
    public ResponseEntity<?> syncFromKanon(
            @RequestHeader(value = ServiceTokenGuard.HEADER, required = false) String serviceToken,
            @Valid @RequestBody KanonSyncRequest request) {
        if (!serviceTokenGuard.matches(serviceToken)) {
            return serviceTokenGuard.unauthorized();
        }
        return ResponseEntity.status(HttpStatus.OK).body(syncService.syncFromKanon(request));
    }
}
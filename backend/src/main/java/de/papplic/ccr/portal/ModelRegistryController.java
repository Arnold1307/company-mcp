package de.papplic.ccr.portal;

import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.models.ApprovedModel;
import de.papplic.ccr.models.DataClassification;
import de.papplic.ccr.models.ModelComplianceResult;
import de.papplic.ccr.models.ModelRegistryService;
import de.papplic.ccr.portal.dto.ModelApprovalRequest;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.util.List;

/**
 * Mandantenspezifisches Modell-Register nach Datenklassen. Lesen braucht eine Anmeldung.
 * Pflege (Freigabe, Datenklasse, Deaktivierung) ist dem ADMIN vorbehalten.
 */
@Tag(name = "Models", description = "Approved LLM Model Registry & Compliance")
@RestController
@RequestMapping("/api/v1/models")
@RequiredArgsConstructor
public class ModelRegistryController {

    private final ModelRegistryService modelRegistryService;
    private final RBACAuthorizer rbacAuthorizer;
    private final Scheduler virtualScheduler;

    @Operation(summary = "Get approved models for a data classification",
            responses = @ApiResponse(responseCode = "200", description = "List of approved models"))
    @GetMapping("/approved")
    public Mono<List<ApprovedModel>> getApprovedModels(
            @RequestParam(required = false) String classification,
            @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> {
            DataClassification dc = (classification != null && !classification.isBlank())
                    ? DataClassification.parse(classification)
                    : null;
            return modelRegistryService.getApprovedModelsForClassification(principal.tenantId(), dc);
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Check model compliance against a data classification",
            responses = @ApiResponse(responseCode = "200", description = "Compliance check result"))
    @GetMapping("/check")
    public Mono<ModelComplianceResult> checkCompliance(
            @RequestParam String model,
            @RequestParam(defaultValue = "INTERNAL") String classification,
            @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> {
            DataClassification dc = DataClassification.parse(classification);
            return modelRegistryService.checkCompliance(principal.tenantId(), model, dc);
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "List all registry entries of the tenant, including inactive (ADMIN)",
            responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/registry")
    public Mono<List<ApprovedModel>> listRegistry(@AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> {
            rbacAuthorizer.requireAdmin(principal.tenantId(), principal);
            return modelRegistryService.listAll(principal.tenantId());
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Create or update a registry entry (ADMIN)",
            responses = @ApiResponse(responseCode = "200"))
    @PutMapping("/registry")
    public Mono<ApprovedModel> saveRegistryEntry(@Valid @RequestBody ModelApprovalRequest request,
                                                 @AuthenticationPrincipal TprPrincipal principal) {
        return Mono.fromCallable(() -> {
            rbacAuthorizer.requireAdmin(principal.tenantId(), principal);
            ApprovedModel model = new ApprovedModel(
                    request.modelId(),
                    request.displayName(),
                    request.provider(),
                    DataClassification.parse(request.maxClassification()),
                    request.hostingType(),
                    request.description(),
                    request.active() == null || request.active());
            return modelRegistryService.save(principal.tenantId(), model);
        }).subscribeOn(virtualScheduler);
    }
}

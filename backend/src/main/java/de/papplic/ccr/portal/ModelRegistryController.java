package de.papplic.ccr.portal;

import de.papplic.ccr.config.RBACAuthorizer;
import de.papplic.ccr.iam.TprPrincipal;
import de.papplic.ccr.gateway.AliasRegistryService;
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
    private final AliasRegistryService aliasRegistryService;
    private final RBACAuthorizer rbacAuthorizer;

    @Operation(summary = "Get approved models for a data classification",
            responses = @ApiResponse(responseCode = "200", description = "List of approved models"))
    @GetMapping("/approved")
    public List<ApprovedModel> getApprovedModels(
            @RequestParam(required = false) String classification,
            @AuthenticationPrincipal TprPrincipal principal) {
        DataClassification dc = (classification != null && !classification.isBlank())
                ? DataClassification.parse(classification)
                : null;
        return modelRegistryService.getApprovedModelsForClassification(principal.tenantId(), dc);
    }

    @Operation(summary = "Check model compliance against a data classification",
            responses = @ApiResponse(responseCode = "200", description = "Compliance check result"))
    @GetMapping("/check")
    public ModelComplianceResult checkCompliance(
            @RequestParam String model,
            @RequestParam(defaultValue = "INTERNAL") String classification,
            @AuthenticationPrincipal TprPrincipal principal) {
        DataClassification dc = DataClassification.parse(classification);
        return modelRegistryService.checkCompliance(principal.tenantId(), model, dc);
    }

    @Operation(summary = "List all registry entries of the tenant, including inactive (ADMIN)",
            responses = @ApiResponse(responseCode = "200"))
    @GetMapping("/registry")
    public List<ApprovedModel> listRegistry(@AuthenticationPrincipal TprPrincipal principal) {
        rbacAuthorizer.requireAdmin(principal.tenantId(), principal);
        return modelRegistryService.listAll(principal.tenantId());
    }

    @Operation(summary = "Create or update a registry entry (ADMIN)",
            responses = @ApiResponse(responseCode = "200"))
    @PutMapping("/registry")
    public ApprovedModel saveRegistryEntry(@Valid @RequestBody ModelApprovalRequest request,
                                           @AuthenticationPrincipal TprPrincipal principal) {
        rbacAuthorizer.requireAdmin(principal.tenantId(), principal);
        DataClassification classification = DataClassification.parse(request.maxClassification());
        ApprovedModel model = new ApprovedModel(
                request.modelId(),
                request.displayName(),
                request.provider(),
                classification,
                request.hostingType(),
                request.description(),
                request.active() == null || request.active());
        ApprovedModel saved = modelRegistryService.save(principal.tenantId(), model);
        if (request.alias() != null && !request.alias().isBlank()) {
            aliasRegistryService.retarget(principal.tenantId(), request.alias(), classification, saved.modelId());
        }
        return saved;
    }
}

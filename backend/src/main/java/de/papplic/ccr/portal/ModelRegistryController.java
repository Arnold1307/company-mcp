package de.papplic.ccr.portal;

import de.papplic.ccr.models.ApprovedModel;
import de.papplic.ccr.models.DataClassification;
import de.papplic.ccr.models.ModelComplianceResult;
import de.papplic.ccr.models.ModelRegistryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Scheduler;

import java.util.List;

/**
 * REST API for the corporate LLM model register according to data classifications.
 */
@Tag(name = "Models", description = "Approved LLM Model Registry & Compliance")
@RestController
@RequestMapping("/api/v1/models")
@RequiredArgsConstructor
public class ModelRegistryController {

    private final ModelRegistryService modelRegistryService;
    private final Scheduler virtualScheduler;

    @Operation(summary = "Get approved models for a data classification",
            responses = @ApiResponse(responseCode = "200", description = "List of approved models"))
    @GetMapping("/approved")
    public Mono<List<ApprovedModel>> getApprovedModels(
            @RequestParam(required = false) String classification) {
        return Mono.fromCallable(() -> {
            DataClassification dc = (classification != null && !classification.isBlank())
                    ? DataClassification.parse(classification)
                    : null;
            return modelRegistryService.getApprovedModelsForClassification(dc);
        }).subscribeOn(virtualScheduler);
    }

    @Operation(summary = "Check model compliance against a data classification",
            responses = @ApiResponse(responseCode = "200", description = "Compliance check result"))
    @GetMapping("/check")
    public Mono<ModelComplianceResult> checkCompliance(
            @RequestParam String model,
            @RequestParam(defaultValue = "INTERNAL") String classification) {
        return Mono.fromCallable(() -> {
            DataClassification dc = DataClassification.parse(classification);
            return modelRegistryService.checkCompliance(model, dc);
        }).subscribeOn(virtualScheduler);
    }
}

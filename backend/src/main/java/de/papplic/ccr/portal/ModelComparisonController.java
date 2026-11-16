package de.papplic.ccr.portal;

import de.papplic.ccr.models.ModelComparisonService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/models")
public class ModelComparisonController {

    private final ModelComparisonService modelComparisonService;
    private final ServiceTokenGuard serviceTokenGuard;

    public ModelComparisonController(ModelComparisonService modelComparisonService,
                                     ServiceTokenGuard serviceTokenGuard) {
        this.modelComparisonService = modelComparisonService;
        this.serviceTokenGuard = serviceTokenGuard;
    }

    @PostMapping("/comparisons")
    public ResponseEntity<?> record(
            @RequestHeader(value = ServiceTokenGuard.HEADER, required = false) String serviceToken,
            @RequestBody ModelComparisonRequest request) {
        if (!serviceTokenGuard.allowsTenant(serviceToken, request == null ? null : request.tenantId())) {
            return serviceTokenGuard.unauthorized();
        }
        if (request == null || request.qualityScore() == null || request.costEur() == null) {
            throw new IllegalArgumentException("qualityScore and costEur are required");
        }
        if (request.tenantId() == null) {
            throw new IllegalArgumentException("tenantId is required");
        }
        return ResponseEntity.ok(modelComparisonService.record(
                request.tenantId(),
                request.modelId(),
                request.modelVersion(),
                request.dataClassification(),
                request.datasetVersion(),
                request.skillHash(),
                request.qualityScore(),
                request.costEur()));
    }

    @GetMapping("/comparisons")
    public ResponseEntity<?> list(
            @RequestHeader(value = ServiceTokenGuard.HEADER, required = false) String serviceToken,
            @RequestParam java.util.UUID tenantId) {
        if (!serviceTokenGuard.allowsTenant(serviceToken, tenantId)) {
            return serviceTokenGuard.unauthorized();
        }
        return ResponseEntity.ok(modelComparisonService.list(tenantId));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<String> badRequest(IllegalArgumentException exception) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .contentType(MediaType.TEXT_PLAIN)
                .body(exception.getMessage());
    }
}
